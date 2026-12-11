// CORS headers. The receipt function is server-to-server, but answering preflight keeps manual
// testing from a browser (e.g. the Supabase dashboard) predictable.

export const corsHeaders: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, x-webhook-secret",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

/** Returns a 204 for a CORS preflight, otherwise null. */
export function preflight(req: Request): Response | null {
  return req.method === "OPTIONS"
    ? new Response(null, { status: 204, headers: corsHeaders })
    : null;
}
