"use client";

import { FormEvent, useEffect, useState } from "react";
import { Activity, BookOpen, FileUp, Play, RefreshCw, Send } from "lucide-react";
import { API_BASE_URL } from "@/lib/api/client";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";

type ApiResult = { label: string; status: number; durationMs: number; body: unknown; ok: boolean };
type Course = { id: string; code: string; name: string; description?: string };

export default function ApiTestPage() {
  const [courseId, setCourseId] = useState("");
  const [courses, setCourses] = useState<Course[]>([]);
  const [code, setCode] = useState("DEMO-101");
  const [name, setName] = useState("Môn học kiểm thử RAG");
  const [description, setDescription] = useState("Course được tạo từ trang API test");
  const [question, setQuestion] = useState("Hãy tóm tắt nội dung bài giảng.");
  const [quizCount, setQuizCount] = useState("3");
  const [role, setRole] = useState("PRIMARY");
  const [title, setTitle] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const [results, setResults] = useState<ApiResult[]>([]);
  const [lastError, setLastError] = useState<string | null>(null);

  useEffect(() => {
    const saved = window.localStorage.getItem("rag-api-test-course-id");
    if (saved) setCourseId(saved);
  }, []);

  useEffect(() => {
    if (courseId) window.localStorage.setItem("rag-api-test-course-id", courseId);
  }, [courseId]);

  async function request(label: string, path: string, init?: RequestInit) {
    const started = performance.now();
    try {
      const response = await fetch(`${API_BASE_URL}${path}`, init);
      const text = await response.text();
      let body: unknown = text;
      try { body = text ? JSON.parse(text) : null; } catch { /* preserve plain text */ }
      const result = { label, status: response.status, durationMs: Math.round(performance.now() - started), body, ok: response.ok };
      setResults((previous) => [result, ...previous]);
      setLastError(response.ok ? null : `${label}: HTTP ${response.status}`);
      return body;
    } catch (error) {
      const message = error instanceof Error ? error.message : "Không thể kết nối backend.";
      setLastError(`${label}: ${message}`);
      const result = { label, status: 0, durationMs: Math.round(performance.now() - started), body: { error: message }, ok: false };
      setResults((previous) => [result, ...previous]);
      return null;
    }
  }

  async function run(label: string, path: string, init?: RequestInit) {
    setBusy(true);
    await request(label, path, init);
    setBusy(false);
  }

  async function loadCourses() {
    setBusy(true);
    const body = await request("Liệt kê khóa học", "/api/v1/courses");
    if (Array.isArray(body)) setCourses(body as Course[]);
    setBusy(false);
  }

  async function createCourse(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    const body = await request("Tạo khóa học", "/api/v1/courses", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code, name, description }),
    });
    if (body && typeof body === "object" && "id" in body) {
      const created = body as Course;
      setCourseId(created.id);
      setCourses((items) => [created, ...items.filter((item) => item.id !== created.id)]);
    }
    setBusy(false);
  }

  async function uploadDocument(event: FormEvent) {
    event.preventDefault();
    if (!courseId || !file) return;
    const form = new FormData();
    if (title.trim()) form.set("title", title.trim());
    form.set("file", file);
    await run("Upload và ingest tài liệu", `/api/v1/courses/${courseId}/documents?role=${role}`, { method: "POST", body: form });
  }

  const withCourse = (suffix: string) => courseId ? `/api/v1/courses/${courseId}${suffix}` : "";
  const jsonPost = (body: unknown): RequestInit => ({ method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });

  return (
    <div className="mx-auto max-w-6xl space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <div className="flex items-center gap-2"><Activity className="h-5 w-5 text-primary" /><h1 className="text-2xl font-bold tracking-tight">API Test Console</h1></div>
          <p className="mt-1 text-sm text-muted-foreground">Thử các endpoint backend, xem mã HTTP, thời gian phản hồi và JSON trả về.</p>
        </div>
        <Badge variant="secondary" className="max-w-full break-all">Backend: {API_BASE_URL}</Badge>
      </div>

      {lastError && <Alert variant="destructive"><AlertTitle>Request chưa thành công</AlertTitle><AlertDescription>{lastError}. Kiểm tra backend, database, CORS và API key nếu gọi tính năng AI.</AlertDescription></Alert>}

      <div className="grid gap-5 lg:grid-cols-2">
        <Card>
          <CardHeader><CardTitle className="flex items-center gap-2"><Activity className="h-4 w-4" />Health và khóa học</CardTitle><CardDescription>Kiểm tra backend/database, liệt kê và tạo course.</CardDescription></CardHeader>
          <CardContent className="space-y-4">
            <div className="flex flex-wrap gap-2">
              <Button variant="outline" disabled={busy} onClick={() => void run("Health check", "/api/v1/health")}><Play className="mr-2 h-4 w-4" />Health check</Button>
              <Button variant="outline" disabled={busy} onClick={() => void loadCourses()}><RefreshCw className="mr-2 h-4 w-4" />Liệt kê course</Button>
            </div>
            <form onSubmit={createCourse} className="space-y-3 rounded-lg border p-3">
              <p className="text-sm font-medium">Tạo course mới</p>
              <Input required value={code} onChange={(event) => setCode(event.target.value)} placeholder="Mã môn, ví dụ CS301" />
              <Input required value={name} onChange={(event) => setName(event.target.value)} placeholder="Tên môn học" />
              <Input value={description} onChange={(event) => setDescription(event.target.value)} placeholder="Mô tả (tùy chọn)" />
              <Button type="submit" disabled={busy}>Tạo course</Button>
            </form>
            <div className="space-y-2">
              <label className="text-sm font-medium" htmlFor="course-id">Course ID dùng cho các API RAG</label>
              <Input id="course-id" value={courseId} onChange={(event) => setCourseId(event.target.value)} placeholder="UUID course" />
              {courses.length > 0 && <div className="space-y-1">{courses.map((course) => <button key={course.id} type="button" onClick={() => setCourseId(course.id)} className="flex w-full items-center justify-between rounded border px-3 py-2 text-left text-sm hover:bg-muted"><span><BookOpen className="mr-2 inline h-4 w-4" />{course.code} — {course.name}</span><span className="text-xs text-muted-foreground">Chọn</span></button>)}</div>}
            </div>
          </CardContent>
        </Card>

        <Card>
          <CardHeader><CardTitle className="flex items-center gap-2"><FileUp className="h-4 w-4" />Tài liệu và RAG</CardTitle><CardDescription>Upload gọi embedding; các endpoint phân tích cần tài liệu đã ingest.</CardDescription></CardHeader>
          <CardContent className="space-y-4">
            <form onSubmit={uploadDocument} className="space-y-3 rounded-lg border p-3">
              <p className="text-sm font-medium">Upload PDF/PPTX</p>
              <div className="grid gap-3 sm:grid-cols-2"><Input value={title} onChange={(event) => setTitle(event.target.value)} placeholder="Tên tài liệu (tùy chọn)" /><select className="h-10 rounded-md border bg-background px-3 text-sm" value={role} onChange={(event) => setRole(event.target.value)}><option value="PRIMARY">PRIMARY</option><option value="SECONDARY">SECONDARY</option></select></div>
              <Input type="file" accept=".pdf,.pptx,application/pdf,application/vnd.openxmlformats-officedocument.presentationml.presentation" onChange={(event) => setFile(event.target.files?.[0] ?? null)} />
              <Button type="submit" disabled={busy || !courseId || !file}>Upload và ingest</Button>
              <p className="text-xs text-muted-foreground">Upload chạy đồng bộ, có thể mất thời gian và tiêu thụ quota embedding.</p>
            </form>
            <div className="grid gap-2 sm:grid-cols-2">
              <Button variant="outline" disabled={busy || !courseId} onClick={() => void run("Danh sách tài liệu", withCourse("/documents"))}>Danh sách tài liệu</Button>
              <Button variant="outline" disabled={busy || !courseId} onClick={() => void run("Alignment", withCourse("/alignment"), { method: "POST" })}>Alignment</Button>
              <Button variant="outline" disabled={busy || !courseId} onClick={() => void run("Phát hiện discrepancy", withCourse("/discrepancies/detect"), { method: "POST" })}>Discrepancy</Button>
              <Button variant="outline" disabled={busy || !courseId} onClick={() => void run("Retrieval evaluation", withCourse("/evaluation/retrieval?topK=6"), { method: "POST" })}>Retrieval evaluation</Button>
            </div>
            <form onSubmit={(event) => { event.preventDefault(); if (courseId) void run("Hỏi đáp", withCourse("/qa"), jsonPost({ question })); }} className="flex gap-2">
              <Input value={question} onChange={(event) => setQuestion(event.target.value)} placeholder="Câu hỏi gửi tới RAG" />
              <Button aria-label="Gửi câu hỏi" disabled={busy || !courseId}><Send className="h-4 w-4" /></Button>
            </form>
            <div className="flex gap-2"><Input className="max-w-24" type="number" min="1" max="20" value={quizCount} onChange={(event) => setQuizCount(event.target.value)} /><Button variant="outline" disabled={busy || !courseId} onClick={() => void run("Tạo quiz", withCourse("/quiz"), jsonPost({ count: Number(quizCount) }))}>Tạo quiz</Button></div>
          </CardContent>
        </Card>
      </div>

      <Card>
        <CardHeader className="flex flex-row items-center justify-between"><div><CardTitle>Kết quả request</CardTitle><CardDescription>Request mới nhất hiển thị trước; response được giữ trong trang hiện tại.</CardDescription></div><Button variant="ghost" size="sm" onClick={() => setResults([])}>Xóa kết quả</Button></CardHeader>
        <CardContent className="space-y-3">
          {results.length === 0 ? <p className="rounded-lg border border-dashed p-6 text-center text-sm text-muted-foreground">Chưa có request nào. Chọn một thao tác phía trên để bắt đầu.</p> : results.map((result, index) => <details key={`${result.label}-${index}`} className="rounded-lg border p-3" open={index === 0}><summary className="flex cursor-pointer list-none flex-wrap items-center gap-2 text-sm font-medium"><Badge variant={result.ok ? "secondary" : "destructive"}>{result.status || "ERR"}</Badge><span>{result.label}</span><span className="ml-auto text-xs text-muted-foreground">{result.durationMs} ms</span></summary><pre className="mt-3 max-h-96 overflow-auto rounded-md bg-slate-950 p-3 text-xs text-slate-100">{JSON.stringify(result.body, null, 2)}</pre></details>)}
        </CardContent>
      </Card>
    </div>
  );
}
