// Structured JSON logs, one object per line, readable in the Supabase function logs.

export type LogLevel = "debug" | "info" | "warn" | "error";
export type Logger = (level: LogLevel, msg: string, fields?: Record<string, unknown>) => void;

export function createLogger(fn: string): Logger {
  return (level, msg, fields = {}) => {
    const line = JSON.stringify({ level, fn, msg, ...fields, ts: new Date().toISOString() });
    if (level === "error") console.error(line);
    else if (level === "warn") console.warn(line);
    else console.log(line);
  };
}

/** A logger that records instead of printing (tests). */
export function memoryLogger(): Logger & { lines: { level: LogLevel; msg: string }[] } {
  const lines: { level: LogLevel; msg: string }[] = [];
  const log = ((level: LogLevel, msg: string) => {
    lines.push({ level, msg });
  }) as Logger & { lines: { level: LogLevel; msg: string }[] };
  log.lines = lines;
  return log;
}

/** Error message suitable for logs: the message only, never the stack or attached payloads. */
export function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}
