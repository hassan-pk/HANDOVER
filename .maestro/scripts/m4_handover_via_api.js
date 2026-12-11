// M4 helper: prepares handover state through the real M3 RPCs, as the seeded users.
// Creates a fresh asset named ASSET_NAME (owner). RESPOND: "none" = asset only; "submit" = also
// issue it to RECEIVER_EMAIL (pending); "confirmed" / "rejected" = and answer as the receiver.
// Outputs: output.assetId, output.assetQrToken, output.handoverId.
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
function memberId(token) {
  var user = must(call("GET", "/auth/v1/user", undefined, token), "read user");
  return must(call("GET", "/rest/v1/organization_members?organization_id=eq." + ORG_ID + "&user_id=eq." + user.id + "&select=id"), "member id")[0].id;
}
function uuid() {
  return "xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx".replace(/x/g, function () { return Math.floor(Math.random() * 16).toString(16); });
}
var owner = signIn(OWNER_EMAIL);
var receiver = signIn(RECEIVER_EMAIL);
var asset = must(call("POST", "/rest/v1/rpc/create_asset", { p: { client_id: uuid(), organization_id: ORG_ID, name: ASSET_NAME, category: "Tool" } }, owner), "create_asset");
output.assetId = asset.id;
output.assetQrToken = asset.qr_token;
if (typeof RESPOND !== "undefined" && RESPOND !== "none") {
  var h = must(call("POST", "/rest/v1/rpc/submit_handover", { p: {
    client_id: uuid(), organization_id: ORG_ID, type: "issue", asset_id: asset.id,
    sender_member_id: memberId(owner), receiver_member_id: memberId(receiver),
    sender_ack: { client_id: uuid(), condition: "good" },
    accessories: [{ name: "Charger", quantity: 1, present_at_send: true }] } }, owner), "submit_handover");
  output.handoverId = h.id;
  if (RESPOND === "confirmed" || RESPOND === "rejected") {
    must(call("POST", "/rest/v1/rpc/respond_to_handover", { p: { handover_id: h.id, client_id: uuid(), decision: RESPOND,
      condition: "good", notes: RESPOND === "rejected" ? "Not the right item" : null } }, receiver), "respond_to_handover");
  }
}
console.log("Prepared " + ASSET_NAME + " (" + asset.id + ")");
