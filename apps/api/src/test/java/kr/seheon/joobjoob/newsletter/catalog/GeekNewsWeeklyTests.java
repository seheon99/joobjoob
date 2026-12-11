package kr.seheon.joobjoob.newsletter.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import kr.seheon.joobjoob.feed.LetterArticle;
import kr.seheon.joobjoob.newsletter.MailContent;
import org.junit.jupiter.api.Test;

/** Seam 3: the bean's parsing and classification against saved letters. */
class GeekNewsWeeklyTests {

	private final GeekNewsWeekly source = new GeekNewsWeekly();

	@Test
	void aLetterBecomesOneArticlePerPieceInLetterOrderWithTheSponsorLabelled() {
		MailContent letter = fixture("letter.eml");

		assertThat(source.isConfirmation(letter)).isFalse();
		assertThat(source.isNotALetter(letter)).isFalse();
		assertThat(source.parse(letter)).containsExactly(
				new LetterArticle("Postgres 18의 uuidv7 기본 지원",
						"PostgreSQL 18부터 uuidv7()이 내장 함수로 추가되어 시간 순 정렬이 가능한 UUID를 확장 없이 만들 수 있음",
						"https://news.hada.io/topic?id=20101", false),
				new LetterArticle("Rust로 다시 작성한 grep 대체 도구 비교",
						"ripgrep, ugrep, sift 등 주요 도구를 대용량 저장소에서 벤치마크한 결과 정리",
						"https://news.hada.io/topic?id=20102", false),
				new LetterArticle("개발자를 위한 클라우드 크레딧 30만원 지원", "신규 가입 시 3개월간 사용할 수 있는 크레딧을 드립니다.",
						"https://ads.example.com/landing?utm_source=geeknews&utm_medium=newsletter", true),
				new LetterArticle("SQLite를 프로덕션에서 쓰는 이유", "단일 서버 서비스에서 SQLite가 충분한 경우와 운영 시 주의할 점",
						"https://news.hada.io/topic?id=20103", false));
	}

	@Test
	void aConfirmationIsRecognisedAndIsNotALetter() {
		MailContent confirmation = fixture("confirmation.eml");

		assertThat(source.isConfirmation(confirmation)).isTrue();
		assertThat(source.isNotALetter(confirmation)).isTrue();
	}

	@Test
	void theLetterHeadersMatchTheBean() {
		MailContent letter = fixture("letter.eml");

		assertThat(letter.listId()).isEqualTo(source.listId());
		assertThat(source.senders()).contains(letter.from());
	}

	@Test
	void recognizesTheDeliveredSenderWithoutAListId() {
		MailContent letter = fixture("delivered-format.eml");

		assertThat(letter.listId()).isNull();
		assertThat(source.senders()).contains(letter.from());
		assertThat(source.isNotALetter(letter)).isFalse();
	}

	@Test
	void parsesTheDeliveredTopicListInOrder() {
		assertThat(source.parse(fixture("delivered-format.eml"))).containsExactly(
				new LetterArticle("First topic", "First paragraph. Second paragraph.",
						"https://news.hada.io/topic?id=1&utm_source=weekly", false),
				new LetterArticle("Sponsor topic", "Sponsor description.", "https://example.com/sponsor", true),
				new LetterArticle("Last topic", null, "https://news.hada.io/topic?id=3", false));
	}

	@Test
	void mailWithoutPiecesParsesToNothing() {
		assertThat(source.parse(MailContent.parse("""
				From: weekly@hada.io\r
				Subject: [GeekNews Weekly] #302\r
				Content-Type: text/plain; charset=utf-8\r
				\r
				Hello.\r
				""".getBytes()))).isEmpty();
	}

	static MailContent fixture(String name) {
		try (InputStream in = GeekNewsWeeklyTests.class.getResourceAsStream("/newsletter/geeknews-weekly/" + name)) {
			return MailContent.parse(in.readAllBytes());
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

}
