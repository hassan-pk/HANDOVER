// Confirms a user that signed up through the app, exactly as clicking the e-mail link would
// (Auth admin API, email_confirm). Input: EMAIL.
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

var users = must(call("GET", "/auth/v1/admin/users?page=1&per_page=1000"), "list users").users;
var user = null;
for (var i = 0; i < users.length; i++) if (users[i].email === EMAIL.toLowerCase()) user = users[i];
if (!user) throw new Error("Sign-up did not create an auth user for " + EMAIL);
if (user.email_confirmed_at) throw new Error("User " + EMAIL + " was already confirmed: confirmation e-mails are expected to be required");
must(call("PUT", "/auth/v1/admin/users/" + user.id, { email_confirm: true }), "confirm user");
console.log("Confirmed " + EMAIL + " (" + user.id + ")");
