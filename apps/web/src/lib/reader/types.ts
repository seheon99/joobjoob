export type Article = {
  id: string;
  title: string;
  summary: string;
  url: string;
  imageUrl: string | null;
  publishedAt: string | null;
  /** An Ad from a letter's sponsor block, shown with the 광고 label. */
  ad: boolean;
  source: { kind: string; title: string; feedId?: string };
};

export type Decision = "pick" | "discard";

/** A decided article in the Library, with when it was decided. */
export type LibraryArticle = Article & { decidedAt: string };

/** The Library's lists, each newest decision first: 챙긴 소식, 읽은 소식 and 버린 소식. */
export type Library = {
  picked: LibraryArticle[];
  read: LibraryArticle[];
  discarded: LibraryArticle[];
};
