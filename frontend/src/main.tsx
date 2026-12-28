import React, { useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import {
  Activity,
  ArrowRight,
  Check,
  ChevronRight,
  CircleAlert,
  ClipboardList,
  FileSearch,
  Headphones,
  History,
  LogOut,
  MessageSquare,
  Phone,
  Plus,
  RefreshCw,
  Search,
  Send,
  ShieldCheck,
  X,
} from "lucide-react";
import "./styles.css";

type Session = {
  username: string;
  canWrite: boolean;
  csrfToken: string;
  demo: boolean;
  aiMode: string;
  voiceEnabled: boolean;
};
type Evidence = { id: string; description: string; source: string };
type Case = {
  id: string;
  title: string;
  channel: string;
  amount: number;
  currency: string;
  status: string;
  risk: number;
  observedAt: string;
  evidence: Evidence[];
};
type Audit = {
  id: string;
  actor: string;
  action: string;
  caseId: string;
  detail: string;
  occurredAt: string;
};
type Message = {
  id?: string;
  role: string;
  content: string;
  mode?: string;
  sources?: string[];
};
type Reply = {
  conversationId: string;
  text: string;
  mode: string;
  sources: string[];
  caseId: string | null;
  confirmationRequired: boolean;
};
type CallSession = {
  id: string;
  transport: string;
  createdAt: string;
  turns: number;
};
let csrf = "";

class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); }
}

async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch(path, {
    ...options,
    credentials: "same-origin",
    headers: {
      "Content-Type": "application/json",
      "X-CSRF-TOKEN": csrf,
      ...options.headers,
    },
  });
  if (!response.ok) {
    if (response.status === 401) window.dispatchEvent(new Event("signed-out"));
    throw new ApiError(
      (
        {
          401: "Your session ended. Sign in again.",
          403: "This action is not permitted. Refresh and sign in again.",
          404: "This record is no longer available.",
          409: "Phone transcripts are read-only in the console.",
          429: "Too many requests. Please wait one minute.",
          410: "This conversation has ended. Start a new conversation.",
          503: "Live voice is not configured yet.",
        } as Record<number, string>
      )[response.status] ||
        "The request could not be completed. Please try again.",
      response.status,
    );
  }
  return response.status === 204 ? (undefined as T) : response.json();
}
const post = <T,>(path: string, data: unknown = {}) =>
  api<T>(path, { method: "POST", body: JSON.stringify(data) });
const human = (value: string) => value.toLowerCase().replaceAll("_", " ");
const date = (value: string) =>
  new Intl.DateTimeFormat("en-GB", {
    dateStyle: "medium",
    timeStyle: "short",
    timeZone: "UTC",
  }).format(new Date(value));
const money = (row: Case) =>
  new Intl.NumberFormat("en-GB", {
    style: "currency",
    currency: row.currency,
  }).format(row.amount);
function Badge({ value }: { value: string }) {
  return <span className={`badge ${value.toLowerCase()}`}>{human(value)}</span>;
}

function App() {
  const [session, setSession] = useState<Session | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [error, setError] = useState("");
  const [page, setPage] = useState("Cases");
  const [cases, setCases] = useState<Case[]>([]);
  const [events, setEvents] = useState<Audit[]>([]);
  const [selected, setSelected] = useState<Case | null>(null);
  const [filter, setFilter] = useState("");
  const [channel, setChannel] = useState("ALL");
  const [busy, setBusy] = useState(false);
  const [chatId, setChatId] = useState("");
  const [messages, setMessages] = useState<Message[]>([]);
  const [prompt, setPrompt] = useState("");
  const [pending, setPending] = useState(false);
  const [callSessions, setCallSessions] = useState<CallSession[]>([]);
  const [historySelection, setHistorySelection] = useState<CallSession | null>(null);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyError, setHistoryError] = useState("");
  const [code, setCode] = useState<{
    code: string;
    expiresAt: string;
    phoneNumber: string;
  } | null>(null);
  const bottom = useRef<HTMLDivElement>(null);
  const sending = useRef(false);
  const conversationGeneration = useRef(0);
  const sessionIdentity = useRef("");
  const phoneHistory = historySelection?.transport === "TWILIO";

  function resetConversation() {
    conversationGeneration.current++;
    sending.current = false;
    setBusy(false);
    setChatId("");
    setMessages([]);
    setPending(false);
    setPrompt("");
    setHistorySelection(null);
    setHistoryLoading(false);
    setHistoryError("");
  }
  function clearSession() {
    sessionIdentity.current = "";
    setSession(null);
    resetConversation();
    setCases([]); setEvents([]); setSelected(null); setCallSessions([]); setCode(null);
  }

  async function loadSession() {
    try {
      const value = await api<Session>("/api/v1/session");
      csrf = value.csrfToken;
      sessionIdentity.current = value.username;
      setSession(value);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoaded(true);
    }
  }
  async function refresh() {
    const owner = sessionIdentity.current;
    if (!owner) return;
    const rows = await api<Case[]>("/api/v1/cases");
    if (sessionIdentity.current !== owner) return;
    setCases(rows);
    setSelected((old) =>
      old ? rows.find((r) => r.id === old.id) || null : null,
    );
    const audit = await api<Audit[]>("/api/v1/audit");
    if (sessionIdentity.current !== owner) return;
    setEvents(audit);
    const recent = await api<CallSession[]>("/api/v1/conversations");
    if (sessionIdentity.current !== owner) return;
    setCallSessions(recent);
  }
  useEffect(() => {
    void loadSession();
    const handler = () => {
      clearSession();
      void loadSession();
    };
    window.addEventListener("signed-out", handler);
    return () => window.removeEventListener("signed-out", handler);
  }, []);
  useEffect(() => {
    if (!session?.username) return;
    void refresh().catch((e) => setError(e.message));
    const timer = window.setInterval(
      () => void refresh().catch((e) => setError(e.message)),
      8000,
    );
    return () => clearInterval(timer);
  }, [session?.username]);
  useEffect(() => {
    if (!historySelection || !session?.username || page !== "Assistant") {
      setHistoryLoading(false);
      return;
    }
    const selection = historySelection;
    const controller = new AbortController();
    let cancelled = false;
    let timer: number | undefined;
    setHistoryLoading(true);
    setHistoryError("");
    async function updateHistory() {
      let retry = selection.transport === "TWILIO";
      try {
        const rows = await api<Message[]>(`/api/v1/conversations/${selection.id}/turns`, { signal: controller.signal });
        if (cancelled) return;
        setMessages((old) => old.length === rows.length && old.every((message, i) =>
          message.id === rows[i].id && message.content === rows[i].content && message.mode === rows[i].mode
        ) ? old : rows);
        setHistoryError("");
      } catch (e) {
        if (cancelled) return;
        setHistoryError((e as Error).message);
        if (e instanceof ApiError && [401, 403, 404, 410].includes(e.status)) retry = false;
      } finally {
        if (!cancelled) {
          setHistoryLoading(false);
          if (retry) timer = window.setTimeout(() => void updateHistory(), 3000);
        }
      }
    }
    void updateHistory();
    return () => { cancelled = true; controller.abort(); window.clearTimeout(timer); };
  }, [historySelection, session?.username, page]);
  useEffect(() => {
    bottom.current?.scrollIntoView({ behavior: "smooth", block: "nearest" });
  }, [messages, busy]);
  useEffect(() => {
    if (!code) return;
    const timer = window.setTimeout(
      () => setCode(null),
      Math.max(0, new Date(code.expiresAt).getTime() - Date.now()),
    );
    return () => clearTimeout(timer);
  }, [code]);

  async function login(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setError("");
    const form = new FormData(event.currentTarget);
    try {
      const response = await fetch("/api/login", {
        method: "POST",
        headers: {
          "Content-Type": "application/x-www-form-urlencoded",
          "X-CSRF-TOKEN": csrf,
        },
        body: new URLSearchParams({
          username: String(form.get("username")),
          password: String(form.get("password")),
        }),
      });
      if (!response.ok)
        throw new Error("Sign-in failed. Check your username and password.");
      await loadSession();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  async function logout() {
    try {
      await post("/api/logout");
      clearSession();
      await loadSession();
    } catch (e) { setError((e as Error).message); }
  }
  async function send(text: string) {
    if (sending.current || historyLoading || !text.trim()) return;
    const generation = conversationGeneration.current;
    const existingId = phoneHistory ? "" : chatId;
    sending.current = true;
    setBusy(true);
    setError("");
    setPage("Assistant");
    setPrompt("");
    setHistorySelection(null);
    setHistoryError("");
    setChatId(existingId);
    setMessages((old) => [...(phoneHistory ? [] : old), { role: "user", content: text }]);
    try {
      const id =
        existingId || (await post<{ id: string }>("/api/v1/conversations")).id;
      if (generation !== conversationGeneration.current) return;
      setChatId(id);
      const result = await post<Reply>(`/api/v1/conversations/${id}/turns`, {
        text,
      });
      if (generation !== conversationGeneration.current) return;
      setMessages((old) => [
        ...old,
        {
          role: "assistant",
          content: result.text,
          mode: result.mode,
          sources: result.sources,
        },
      ]);
      setPending(result.confirmationRequired);
      if (result.caseId)
        setSelected(cases.find((row) => row.id === result.caseId) || null);
      await refresh();
    } catch (e) {
      if (generation !== conversationGeneration.current) return;
      setError((e as Error).message);
      setPending(false);
    } finally {
      if (generation === conversationGeneration.current) {
        sending.current = false;
        setBusy(false);
      }
    }
  }
  function showHistory(call: CallSession) {
    if (busy) return;
    resetConversation();
    setChatId(call.id);
    setHistorySelection(call);
    setHistoryLoading(true);
  }
  const visible = cases.filter(
    (row) =>
      (page !== "Review queue" || row.status === "ESCALATED") &&
      (channel === "ALL" || row.channel === channel) &&
      `${row.id} ${row.title}`.toLowerCase().includes(filter.toLowerCase()),
  );
  if (!loaded)
    return <main className="loading">Connecting to CaseLine...</main>;
  if (!session?.username)
    return (
      <main className="login">
        <div className="login-brand">
          <ShieldCheck size={38} />
          <h1>CaseLine AI</h1>
          <span>Investigation workspace</span>
        </div>
        <form onSubmit={login}>
          <h2>Sign in</h2>
          <label>
            Username
            <input name="username" autoComplete="username" required />
          </label>
          <label>
            Password
            <input
              name="password"
              type="password"
              autoComplete="current-password"
              required
            />
          </label>
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <button className="primary" disabled={busy}>
            Sign in <ArrowRight size={16} />
          </button>
          {session?.demo && (
            <span className="muted">Fictional demonstration environment</span>
          )}
        </form>
      </main>
    );

  return (
    <div className="app">
      <aside className="sidebar">
        <a className="brand" href="/" aria-label="CaseLine AI home">
          <ShieldCheck />
          <span>
            CaseLine <b>AI</b>
          </span>
        </a>
        <div className="workspace-label">INVESTIGATIONS</div>
        <nav>
          {[
            { label: "Cases", icon: FileSearch },
            { label: "Assistant", icon: Headphones },
            { label: "Review queue", icon: ClipboardList },
            { label: "Audit trail", icon: History },
          ].map(({ label, icon: Icon }) => (
            <button
              key={label}
              className={page === label ? "active" : ""}
              onClick={() => {
                setPage(label);
                setError("");
              }}
            >
              <Icon size={19} />
              <span>{label}</span>
              {label === "Review queue" && (
                <small>
                  {cases.filter((r) => r.status === "ESCALATED").length}
                </small>
              )}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <span className="env">
            <span className="dot" />
            {session.demo ? "Fictional case data" : "Private workspace"}
          </span>
          <div className="identity">
            <span className="avatar">
              {session.username.slice(0, 1).toUpperCase()}
            </span>
            <div>
              <strong>{session.username}</strong>
              <small>
                {session.canWrite ? "Investigator" : "Read-only reviewer"}
              </small>
            </div>
            <button
              title="Sign out"
              className="icon"
              onClick={() => void logout()}
            >
              <LogOut size={17} />
            </button>
          </div>
        </div>
      </aside>
      <main className="workspace">
        <header>
          <div>
            <span className="eyebrow">OPERATIONS / {page.toUpperCase()}</span>
            <h1>{page === "Assistant" ? "Case assistant" : page}</h1>
          </div>
          <div className="header-actions">
            <span
              className={`mode ${session.aiMode === "LIVE_AI" ? "live" : ""}`}
            >
              <Activity size={15} />
              {session.aiMode === "LIVE_AI"
                ? "Live AI configured"
                : "Local rehearsal"}
            </span>
            <button
              className="icon light"
              title="Refresh workspace"
              onClick={() => void refresh().catch((e) => setError(e.message))}
            >
              <RefreshCw size={18} />
            </button>
            <button className="icon light mobile-logout" title="Sign out" onClick={() => void logout()}><LogOut size={17}/></button>
          </div>
        </header>
        {error && (
          <div className="error banner" role="alert">
            <CircleAlert size={18} />
            {error}
            <button
              className="icon"
              title="Dismiss error"
              onClick={() => setError("")}
            >
              <X size={16} />
            </button>
          </div>
        )}
        {(page === "Cases" || page === "Review queue") && (
          <>
            <section className="metrics" aria-label="Case totals">
              <div>
                <span>Recorded cases</span>
                <strong>{cases.length}</strong>
              </div>
              <div>
                <span>Awaiting review</span>
                <strong>
                  {
                    cases.filter((r) =>
                      ["OPEN", "ESCALATED"].includes(r.status),
                    ).length
                  }
                  <i className="amber" />
                </strong>
              </div>
              <div>
                <span>Confirmed fraud</span>
                <strong>
                  {cases.filter((r) => r.status === "CONFIRMED").length}
                  <i className="red" />
                </strong>
              </div>
              <div>
                <span>Cleared</span>
                <strong>
                  {cases.filter((r) => r.status === "CLEARED").length}
                  <i className="green" />
                </strong>
              </div>
            </section>
            <div className="case-layout">
              <section className="case-list">
                <div className="toolbar">
                  <label className="search">
                    <Search size={17} />
                    <input
                      aria-label="Search cases"
                      placeholder="Search cases"
                      value={filter}
                      onChange={(e) => setFilter(e.target.value)}
                    />
                  </label>
                  <select
                    aria-label="Channel filter"
                    value={channel}
                    onChange={(e) => setChannel(e.target.value)}
                  >
                    <option value="ALL">All channels</option>
                    {["ATM", "MOBILE", "WEB"].map((c) => (
                      <option key={c}>{c}</option>
                    ))}
                  </select>
                </div>
                <div className="table-scroll">
                  <table>
                    <thead>
                      <tr>
                        <th>Case / Activity</th>
                        <th>Channel</th>
                        <th>Amount</th>
                        <th>Status</th>
                        <th aria-label="Open case" />
                      </tr>
                    </thead>
                    <tbody>
                      {visible.map((row) => (
                        <tr
                          key={row.id}
                          className={selected?.id === row.id ? "selected" : ""}
                        >
                          <td>
                            <button
                              className="case-link"
                              onClick={() => setSelected(row)}
                            >
                              <b>{row.id}</b>
                              <span>{row.title}</span>
                            </button>
                          </td>
                          <td>
                            <span className="channel">{row.channel}</span>
                          </td>
                          <td className="amount">{money(row)}</td>
                          <td>
                            <Badge value={row.status} />
                          </td>
                          <td>
                            <button
                              className="icon light"
                              title={`Open ${row.id}`}
                              onClick={() => setSelected(row)}
                            >
                              <ChevronRight size={18} />
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  {!visible.length && (
                    <div className="empty">No matching cases.</div>
                  )}
                </div>
                <div className="table-footer">
                  {visible.length} cases <span>Observation dates in UTC</span>
                </div>
              </section>
              <aside className="detail">
                {selected ? (
                  <>
                    <div className="detail-heading">
                      <span className="eyebrow">CASE RECORD</span>
                      <button
                        className="icon light"
                        title="Close case details"
                        onClick={() => setSelected(null)}
                      >
                        <X size={18} />
                      </button>
                    </div>
                    <h2>{selected.id}</h2>
                    <p className="case-title">{selected.title}</p>
                    <Badge value={selected.status} />
                    <dl>
                      <div>
                        <dt>Observed</dt>
                        <dd>{date(selected.observedAt)} UTC</dd>
                      </div>
                      <div>
                        <dt>Recorded risk score</dt>
                        <dd>{selected.risk} / 100</dd>
                      </div>
                      <div>
                        <dt>Amount</dt>
                        <dd>{money(selected)}</dd>
                      </div>
                    </dl>
                    <h3>Recorded evidence</h3>
                    {selected.evidence.map((e) => (
                      <div className="evidence" key={e.id}>
                        <span>{e.id}</span>
                        <p>{e.description}</p>
                        <small>{e.source}</small>
                      </div>
                    ))}
                    <button
                      className="primary full"
                      disabled={busy || historyLoading}
                      onClick={() => void send(`Explain case ${selected.id}`)}
                    >
                      <MessageSquare size={16} /> Discuss case
                    </button>
                    {session.canWrite && selected.status === "OPEN" && (
                      <button
                        className="secondary full"
                        disabled={busy || historyLoading}
                        onClick={() =>
                          void send(`Escalate case ${selected.id}`)
                        }
                      >
                        <ClipboardList size={16} /> Propose escalation
                      </button>
                    )}
                  </>
                ) : (
                  <div className="detail-empty">
                    <FileSearch size={32} />
                    <h2>Case evidence</h2>
                    <p>No case selected</p>
                  </div>
                )}
              </aside>
            </div>
          </>
        )}
        {page === "Assistant" && (
          <div className="assistant-layout">
            <section className="chat">
              <div className="chat-header">
                <div>
                  <Headphones size={20} />
                  <strong>
                    {phoneHistory ? "Phone transcript" : chatId ? "Case conversation" : "New conversation"}
                  </strong>
                </div>
                <button
                  className="icon light"
                  title="New conversation"
                  disabled={busy}
                  onClick={resetConversation}
                >
                  <Plus size={20} />
                </button>
              </div>
              {historyError && <p className="error transcript-error" role="alert">{historyError}</p>}
              <div className="messages" aria-live="polite">
                {messages.length === 0 && !phoneHistory && !historyLoading && !historyError && (
                  <div className="welcome">
                    <div className="assistant-mark">
                      <Headphones size={30} />
                    </div>
                    <h2>What needs a closer look?</h2>
                    <div className="suggestions">
                      {[
                        "What is the latest case?",
                        "How many confirmed fraud cases came from ATM this year?",
                        "Explain case CL-1006",
                      ].map((text) => (
                        <button
                          key={text}
                          onClick={() => void send(text)}
                          disabled={busy}
                        >
                          {text}
                          <ArrowRight size={16} />
                        </button>
                      ))}
                    </div>
                  </div>
                )}
                {messages.map((message, index) => (
                  <article key={message.id || index} className={`message ${message.role}`}>
                    <span className="message-label">
                      {message.role === "user" ? phoneHistory ? "Caller" : "You" : "CaseLine"}
                      {message.mode === "UNAVAILABLE" ? " / unavailable" : ""}
                    </span>
                    <p>{message.content}</p>
                    {!!message.sources?.length && (
                      <div className="sources">
                        {message.sources.map((source) => (
                          <span key={source}>
                            <FileSearch size={12} />
                            {source}
                          </span>
                        ))}
                      </div>
                    )}
                  </article>
                ))}
                {(busy || historyLoading) && (
                  <div className="thinking">
                    <span className="dot" /> {historyLoading ? "Loading conversation..." : "Checking records..."}
                  </div>
                )}
                <div ref={bottom} />
              </div>
              {pending && !phoneHistory && (
                <div className="confirmation">
                  <span>Escalation awaiting confirmation</span>
                  <button
                    disabled={busy}
                    className="secondary"
                    onClick={() => void send("cancel")}
                  >
                    <X size={15} />
                    Cancel
                  </button>
                  <button
                    disabled={busy}
                    className="primary"
                    onClick={() => void send("confirm escalation")}
                  >
                    <Check size={15} />
                    Confirm escalation
                  </button>
                </div>
              )}
              {phoneHistory ? (
                <div className="transcript-footer" role="status">
                  <span><Phone size={15} /> Read-only transcript</span>
                  <span><RefreshCw size={14} /> {historyError ? "Refresh unavailable" : "Auto-refresh"}</span>
                </div>
              ) : <form
                className="composer"
                onSubmit={(e) => {
                  e.preventDefault();
                  void send(prompt);
                }}
              >
                <input
                  aria-label="Message CaseLine"
                  placeholder="Ask about a case or a yearly count..."
                  maxLength={1000}
                  value={prompt}
                  onChange={(e) => setPrompt(e.target.value)}
                  disabled={busy || historyLoading}
                />
                <button
                  className="primary icon"
                  title="Send message"
                  disabled={busy || historyLoading || !prompt.trim()}
                >
                  <Send size={18} />
                </button>
              </form>}
            </section>
            <aside className="conversation-side">
              <section>
                <h2>
                  <Phone size={18} /> Telephone access
                </h2>
                <Badge
                  value={session.voiceEnabled ? "CONFIGURED" : "NOT_CONFIGURED"}
                />
                {code ? (
                  <div className="call-code">
                    <strong>{code.code}</strong>
                    <a href={`tel:${code.phoneNumber}`}>{code.phoneNumber}</a>
                    <small>Expires {date(code.expiresAt)} UTC</small>
                  </div>
                ) : (
                  <button
                    className="secondary full"
                    disabled={!session.voiceEnabled || busy}
                    onClick={async () => {
                      try {
                        setCode(await post("/api/v1/voice/access-codes"));
                      } catch (e) {
                        setError((e as Error).message);
                      }
                    }}
                  >
                    <Phone size={16} />
                    Generate access code
                  </button>
                )}
              </section>
              <section>
                <h2>Recent sessions</h2>
                {callSessions.length ? (
                  callSessions.map((call) => (
                    <button
                      key={call.id}
                      className={`session-row ${chatId === call.id ? "current" : ""}`}
                      aria-pressed={chatId === call.id}
                      onClick={() => showHistory(call)}
                      disabled={busy}
                    >
                      {call.transport === "TWILIO" ? (
                        <Phone size={16} />
                      ) : (
                        <MessageSquare size={16} />
                      )}
                      <span>
                        <strong>
                          {call.transport === "TWILIO"
                            ? "Phone conversation"
                            : "Console conversation"}
                        </strong>
                        <small>{date(call.createdAt)} UTC</small>
                      </span>
                      <ChevronRight size={14} />
                    </button>
                  ))
                ) : (
                  <p className="muted">No sessions yet</p>
                )}
              </section>
            </aside>
          </div>
        )}
        {page === "Audit trail" && (
          <section className="audit-list">
            <div className="section-heading">
              <h2>Recent activity</h2>
              <span>Latest 100 events / UTC</span>
            </div>
            {events.length ? (
              events.map((event) => (
                <article key={event.id} className="audit-row">
                  <div
                    className={`audit-symbol ${event.action.includes("CONFIRMED") ? "confirmed" : ""}`}
                  >
                    <History size={17} />
                  </div>
                  <div>
                    <strong>
                      {human(event.action)}{" "}
                      {event.caseId && <b>{event.caseId}</b>}
                    </strong>
                    <p>{event.detail}</p>
                    <small>
                      {event.actor} / {date(event.occurredAt)} UTC
                    </small>
                  </div>
                </article>
              ))
            ) : (
              <div className="empty">No activity recorded yet.</div>
            )}
          </section>
        )}
        <footer>
          CaseLine AI{" "}
          <span>
            {session.demo
              ? "Synthetic demonstration records"
              : "Decision support workspace"}{" "}
            / No automated fraud decisions
          </span>
        </footer>
      </main>
    </div>
  );
}

createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
