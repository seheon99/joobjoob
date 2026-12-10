package kr.seheon.joobjoob.feed.internal;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kr.seheon.joobjoob.feed.internal.ArticleRows.FeedArticle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LibraryController {

	/** A Feed article card plus when the user decided it. */
	record LibraryArticle(@JsonUnwrapped FeedArticle article, Instant decidedAt) {
	}

	/** 챙긴 소식 (Picked, not Read), 읽은 소식 (Picked and Read) and 버린 소식 (Discarded). */
	record Library(List<LibraryArticle> picked, List<LibraryArticle> read, List<LibraryArticle> discarded) {
	}

	private final JdbcClient jdbc;

	LibraryController(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** The caller's decided articles in three lists, each newest decision first; the feed order doesn't apply. */
	// shortcut: no pagination; add a cursor on (decided_at, article_id) once libraries get long.
	@GetMapping("/v1/library")
	Library library(@AuthenticationPrincipal UUID user) {
		Library library = new Library(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
		jdbc.sql(ArticleRows.SELECT + """
				where s.user_id = :user and s.state <> 'received'
				order by s.decided_at desc, s.article_id
				""")
			.param("user", user)
			.query(rs -> {
				LibraryArticle article = new LibraryArticle(ArticleRows.article(rs),
						ArticleRows.instant(rs.getTimestamp("decided_at")));
				if ("discarded".equals(rs.getString("state"))) {
					library.discarded().add(article);
				}
				else if (rs.getTimestamp("read_at") == null) {
					library.picked().add(article);
				}
				else {
					library.read().add(article);
				}
			});
		return library;
	}

}
