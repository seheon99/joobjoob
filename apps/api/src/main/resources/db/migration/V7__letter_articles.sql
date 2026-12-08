-- ad marks an Ad (shown with the 광고 label). parser_version is the NewsletterSource parser that produced a letter's
-- article; source_title is that newsletter's name for the card. Both stay NULL for RSS articles.
-- A letter's pieces are unique by article_occurrences (mail_id, article_key = piece index), i.e. user + Message-ID + index.
ALTER TABLE articles
    ADD COLUMN ad boolean NOT NULL DEFAULT false,
    ADD COLUMN parser_version text,
    ADD COLUMN source_title text;
