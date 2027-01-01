// Creates an invitation for EMAIL as the seeded owner, through the same RPC the app uses, and
// exposes the one-time token as output.inviteToken (the app only ever shows it in the share sheet).
// output.emailedToken is the other token of the same invitation, which only the email carries; it comes
// from the mailbox that scripts/e2e/seed.sh installs, and is null without the email wiring.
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

var token = signIn(OWNER_EMAIL);
var r = must(call("POST", "/rest/v1/rpc/create_invitation", { p_organization_id: ORG_ID, p_email: EMAIL, p_role: "member" }, token), "create_invitation");
output.inviteToken = r.token;
var mail = must(call("GET", "/rest/v1/e2e_mailbox?invitation_id=eq." + r.invitation_id + "&select=token&order=id.desc&limit=1"), "read mailbox")[0];
output.emailedToken = mail ? mail.token : null;
if (output.emailedToken === output.inviteToken) throw new Error("The inviter received the emailed token of " + EMAIL);
console.log("Invitation token created for " + EMAIL);
