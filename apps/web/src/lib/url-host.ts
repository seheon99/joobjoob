/** The host of a URL, for showing where a feed lives; the input itself when it isn't a valid URL. */
export function urlHost(url: string) {
  try {
    return new URL(url).host;
  } catch {
    return url;
  }
}
