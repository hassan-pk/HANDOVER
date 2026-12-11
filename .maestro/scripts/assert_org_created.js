// Backend check after organization setup: the organization exists with the founder as owner and
// the departments entered in the app. Inputs: NAME, EMAIL, DEPARTMENTS (comma separated).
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

var orgs = must(call("GET", "/rest/v1/organizations?name=eq." + q(NAME) + "&select=id,timezone"), "read organization");
if (orgs.length !== 1) throw new Error("Expected 1 organization named " + NAME + ", found " + orgs.length);
var org = orgs[0];
var depts = must(call("GET", "/rest/v1/departments?organization_id=eq." + org.id + "&select=name"), "read departments")
  .map(function (d) { return d.name; }).sort();
var expected = DEPARTMENTS.split(",").sort();
if (JSON.stringify(depts) !== JSON.stringify(expected)) throw new Error("Departments " + JSON.stringify(depts) + " != " + JSON.stringify(expected));
var profile = must(call("GET", "/rest/v1/profiles?email=eq." + q(EMAIL.toLowerCase()) + "&select=id"), "read profile")[0];
var owners = must(call("GET", "/rest/v1/organization_members?organization_id=eq." + org.id + "&user_id=eq." + profile.id + "&role=eq.owner&status=eq.active&select=id"), "read membership");
if (owners.length !== 1) throw new Error(EMAIL + " is not the active owner of " + NAME);
if (org.timezone !== "Europe/London") throw new Error("Time zone is " + org.timezone + ", expected Europe/London");
console.log("Organization " + org.id + " ok: departments " + depts.join(", ") + ", time zone " + org.timezone);
