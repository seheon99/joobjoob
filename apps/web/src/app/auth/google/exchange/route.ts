import { GOOGLE_CALLBACK_PATH } from "@/lib/account/google-oidc";

export async function POST(request: Request): Promise<Response> {
  const clientId = process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID;
  const clientSecret = process.env.GOOGLE_CLIENT_SECRET;
  if (!clientId || !clientSecret) return new Response(null, { status: 503 });

  // The browser sends Origin on the same-origin POST. Reject cross-site callers.
  const origin = request.headers.get("Origin");
  if (!origin || request.headers.get("Sec-Fetch-Site") !== "same-origin") {
    return new Response(null, { status: 403 });
  }

  const input = await request.json().catch(() => null);
  if (
    typeof input?.code !== "string" ||
    !input.code ||
    input.code.length > 4096 ||
    typeof input.verifier !== "string" ||
    !/^[a-f0-9]{64}$/.test(input.verifier)
  ) {
    return new Response(null, { status: 400 });
  }

  try {
    const response = await fetch("https://oauth2.googleapis.com/token", {
      method: "POST",
      body: new URLSearchParams({
        grant_type: "authorization_code",
        client_id: clientId,
        client_secret: clientSecret,
        redirect_uri: origin + GOOGLE_CALLBACK_PATH,
        code: input.code,
        code_verifier: input.verifier,
      }),
      cache: "no-store",
      redirect: "error",
      signal: AbortSignal.timeout(10_000),
    });
    if (!response.ok) return new Response(null, { status: 401 });
    const { id_token } = await response.json();
    if (typeof id_token !== "string" || !id_token) {
      return new Response(null, { status: 502 });
    }
    return Response.json(
      { idToken: id_token },
      { headers: { "Cache-Control": "no-store" } },
    );
  } catch {
    return new Response(null, { status: 502 });
  }
}
