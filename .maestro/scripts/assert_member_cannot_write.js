// Permission check at the API: the seeded MEMBER cannot create assets or invitations, through the
// RPC or directly through PostgREST, while the same member can read the organization's assets.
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

var token = signIn(MEMBER_EMAIL);
var clientId = "00000000-0000-4000-8000-" + ("000000000000" + Date.now()).slice(-12);
var rpc = call("POST", "/rest/v1/rpc/create_asset", { p: { client_id: clientId, organization_id: ORG_ID, name: "Member attempt", category: "Hack" } }, token);
if (rpc.ok || rpc.raw.indexOf("NOT_AUTHORIZED") < 0) throw new Error("create_asset as member was not refused with NOT_AUTHORIZED: HTTP " + rpc.status + " " + rpc.raw);
var direct = call("POST", "/rest/v1/assets", { client_id: clientId, organization_id: ORG_ID, name: "Member attempt", category: "Hack" }, token);
if (direct.ok) throw new Error("Direct insert into assets as member succeeded: " + direct.raw);
var invite = call("POST", "/rest/v1/rpc/create_invitation", { p_organization_id: ORG_ID, p_email: "intruder@example.com", p_role: "member" }, token);
if (invite.ok) throw new Error("create_invitation as member succeeded");
var visible = must(call("GET", "/rest/v1/assets?organization_id=eq." + ORG_ID + "&name=eq." + q(QR_ASSET_NAME) + "&select=id", undefined, token), "member reads assets");
if (visible.length !== 1) throw new Error("Member cannot read the organization's assets");
var leaked = call("GET", "/rest/v1/assets?name=eq.Member%20attempt&select=id");
if (leaked.body.length !== 0) throw new Error("A member-created asset exists on the server");
console.log("Member refused: create_asset HTTP " + rpc.status + ", insert HTTP " + direct.status + ", invite HTTP " + invite.status);
