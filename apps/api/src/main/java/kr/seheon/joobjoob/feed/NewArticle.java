package kr.seheon.joobjoob.feed;

import java.time.Instant;

/**
 * An article as its source produced it. {@code key} identifies it within its source (an RSS guid or link), so the
 * same entry seen again is the same article.
 */
public record NewArticle(String key, String title, String summary, String url, Instant publishedAt) {
}
