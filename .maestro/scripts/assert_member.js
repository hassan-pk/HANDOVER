// Backend check: EMAIL is an active member of ORG_ID with ROLE.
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

var profile = must(call("GET", "/rest/v1/profiles?email=eq." + q(EMAIL.toLowerCase()) + "&select=id"), "read profile")[0];
if (!profile) throw new Error("No profile for " + EMAIL);
var rows = must(call("GET", "/rest/v1/organization_members?organization_id=eq." + ORG_ID + "&user_id=eq." + profile.id + "&select=role,status"), "read membership");
if (rows.length !== 1 || rows[0].status !== "active" || rows[0].role !== ROLE) throw new Error("Membership of " + EMAIL + ": " + JSON.stringify(rows));
console.log(EMAIL + " is an active " + ROLE);
