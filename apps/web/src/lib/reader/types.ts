export type Article = {
  id: string;
  title: string;
  summary: string;
  url: string;
  imageUrl: string | null;
  publishedAt: string | null;
  source: { kind: string; title: string };
};

export type Decision = "pick" | "discard" | "hold";

export type LibraryEntry = { article: Article; at: string | null };
