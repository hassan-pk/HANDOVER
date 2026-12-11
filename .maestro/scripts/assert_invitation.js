// Backend check: a pending invitation for EMAIL exists in ORG_ID (created through the app).
// Maestro runs this JavaScript on the HOST, so API_URL is the host view of the local stack
// (http://localhost:54321), not the emulator alias 10.0.2.2. Keys are local-stack keys from seed.env.
function call(method, path, body, token) {
  var key = token ? ANON_KEY : SERVICE_ROLE_KEY;
  var options = { method: method, headers: { apikey: key, Authorization: "Bearer " + (token || SERVICE_ROLE_KEY), "Content-Type": "application/json" } };
  if (body !== undefined) options.body = JSON.stringify(body);
  var r = http.request(API_URL + path, options);
  return { ok: r.ok, status: r.status, body: r.body ? json(r.body) : null, raw: r.body };
}
function must(r, what) {
  if (!r.ok) throw new Error(what + " failed: HTTP " + r.status + " " + r.raw);
  return r.body;
}
function signIn(email) {
  return must(call("POST", "/auth/v1/token?grant_type=password", { email: email, password: PASSWORD }, ANON_KEY), "sign in " + email).access_token;
}
function q(v) { return encodeURIComponent(v); }

var rows = must(call("GET", "/rest/v1/organization_invitations?organization_id=eq." + ORG_ID + "&email=eq." + q(EMAIL.toLowerCase()) + "&status=eq.pending&select=id,role"), "read invitations");
if (rows.length !== 1) throw new Error("Expected 1 pending invitation for " + EMAIL + ", found " + rows.length);
console.log("Pending invitation " + rows[0].id + " (" + rows[0].role + ")");
