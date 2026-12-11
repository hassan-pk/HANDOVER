// The public tables and their columns, read from `supabase/migrations/*.sql`, so test fakes can
// refuse any table or column the real schema does not have. Not used at runtime.
//
// The parser understands the style our migrations are written in: `create table public.x (` with one
// column per line up to a line that starts with `);`, and `alter table public.x add column y`.

export type Schema = Map<string, Set<string>>;

const NOT_COLUMNS = /^(constraint|unique|check|primary|foreign|exclude|like)\b/i;

export function parseSchema(sqlFiles: string[]): Schema {
  const schema: Schema = new Map();
  for (const sql of sqlFiles) {
    const lines = sql.split("\n");
    for (let i = 0; i < lines.length; i++) {
      const start = /^\s*create table (?:if not exists )?public\.(\w+)\s*\(/i.exec(lines[i]);
      if (!start) continue;
      const columns = new Set<string>();
      // Parenthesis depth inside the table body: only lines that start at depth 0 begin a column
      // or a table constraint; deeper lines continue a multi-line check expression.
      let depth = 0;
      for (i++; i < lines.length && !(depth === 0 && /^\s*\)/.test(lines[i])); i++) {
        const line = lines[i].replace(/--.*$/, "").replace(/'[^']*'/g, "''").trim();
        const startsAtTop = depth === 0;
        for (const ch of line) depth += ch === "(" ? 1 : ch === ")" ? -1 : 0;
        if (!startsAtTop || !line || NOT_COLUMNS.test(line)) continue;
        const name = /^"?(\w+)"?\s/.exec(line);
        if (name) columns.add(name[1].toLowerCase());
      }
      schema.set(start[1].toLowerCase(), columns);
    }
    // Statements in this repository add one column each.
    const alter = /alter table (?:only )?public\.(\w+)\s+add column (?:if not exists )?(\w+)/gi;
    for (const m of sql.matchAll(alter)) schema.get(m[1].toLowerCase())?.add(m[2].toLowerCase());
  }
  return schema;
}

let cached: Schema | null = null;

/** The schema defined by every migration, in file-name order (needs --allow-read). */
export function migrationSchema(): Schema {
  if (cached) return cached;
  const dir = new URL("../../migrations/", import.meta.url);
  const files = [...Deno.readDirSync(dir)]
    .filter((e) => e.isFile && e.name.endsWith(".sql"))
    .map((e) => e.name)
    .sort();
  cached = parseSchema(files.map((f) => Deno.readTextFileSync(new URL(f, dir))));
  return cached;
}
