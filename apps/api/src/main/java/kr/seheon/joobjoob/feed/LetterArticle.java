package kr.seheon.joobjoob.feed;

/**
 * One piece of a letter as its newsletter's parser produced it. {@code url} links to the piece's own original; for an
 * Ad it is the sponsor's link exactly as given.
 */
public record LetterArticle(String title, String summary, String url, boolean ad) {
}
