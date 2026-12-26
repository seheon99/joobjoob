/** Built into the image, like the sign-in client IDs. */
export const dynamic = "force-static";

/**
 * Lets the iOS app open the mailed sign-in link (a Universal Link). `APPLE_APP_ID` is the app's ID, its Team ID, a
 * dot and its bundle ID; without it no app is claimed.
 */
export function GET(): Response {
  const appId = process.env.APPLE_APP_ID;
  if (!appId) return new Response(null, { status: 404 });
  return Response.json({
    applinks: {
      details: [{ appIDs: [appId], components: [{ "/": "/sign-in/email" }] }],
    },
  });
}
