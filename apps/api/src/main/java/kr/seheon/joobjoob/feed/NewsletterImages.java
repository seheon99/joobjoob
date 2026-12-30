package kr.seheon.joobjoob.feed;

/**
 * The stored image of a catalog newsletter, by its id. The newsletter module implements it, since the catalog depends
 * on the feed and not the other way round.
 */
public interface NewsletterImages {

	/** The image path on this API, or null when none is stored for the newsletter. */
	String imageUrl(String newsletterId);

}
