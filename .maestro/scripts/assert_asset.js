// Backend check: exactly COUNT assets named NAME exist in ORG_ID; when COUNT is 1 the server has
// assigned a tag (AST-…) and a QR token, and SERIAL (if given) matches. Output: output.assetTag.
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

var rows = must(call("GET", "/rest/v1/assets?organization_id=eq." + ORG_ID + "&name=eq." + q(NAME) + "&select=id,client_id,asset_tag,serial_number,qr_token,category"), "read assets");
var expected = parseInt(COUNT, 10);
if (rows.length !== expected) throw new Error("Expected " + expected + " asset(s) named '" + NAME + "' on the server, found " + rows.length);
if (expected === 1) {
  var a = rows[0];
  if (!/^AST-\d+$/.test(a.asset_tag)) throw new Error("Unexpected asset tag " + a.asset_tag);
  if (!a.qr_token) throw new Error("Asset has no QR token");
  if (typeof SERIAL !== "undefined" && SERIAL && a.serial_number !== SERIAL) throw new Error("Serial " + a.serial_number + " != " + SERIAL);
  output.assetTag = a.asset_tag;
}
console.log(rows.length + " asset(s) named '" + NAME + "' on the server");
