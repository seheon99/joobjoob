export type Article = {
  id: string;
  title: string;
  summary: string;
  url: string;
  imageUrl: string | null;
  publishedAt: string | null;
  /** An Ad from a letter's sponsor block, shown with the 광고 label. */
  ad: boolean;
  source: { kind: string; title: string };
};

export type Decision = "pick" | "discard" | "hold";

export type LibraryEntry = { article: Article; at: string | null };
