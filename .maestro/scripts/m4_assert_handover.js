// M4 backend check: the latest handover of ASSET_ID has STATUS (and, when RECEIPT is "yes", a
// receipt_path attached by generate-receipt). Wrap in `retry` when waiting for the receipt.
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
var row = must(call("GET", "/rest/v1/handovers?asset_id=eq." + ASSET_ID + "&order=created_at.desc&limit=1&select=id,status,type,receipt_number,receipt_path,receipt_sha256"), "read handover")[0];
if (!row || row.status !== STATUS) throw new Error("Handover of " + ASSET_ID + ": " + JSON.stringify(row) + ", expected status " + STATUS);
if (typeof RECEIPT !== "undefined" && RECEIPT === "yes" && !row.receipt_path) throw new Error("No receipt attached: " + JSON.stringify(row));
output.receiptNumber = row.receipt_number;
console.log("Handover " + row.id + " is " + row.status);
