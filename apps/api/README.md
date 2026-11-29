# joobjoob API

joobjoob의 백엔드 애플리케이션. 모노레포에서 `apps/web`과 별도로 운영한다.

## 기술 스택

| 항목 | 선택 | 비고 |
| --- | --- | --- |
| 언어 | Java 25 | Gradle toolchain으로 고정 |
| 프레임워크 | Spring Boot 4.2.0 | Spring MVC, Actuator |
| 모듈 구조 | Spring Modulith 2.2.0 | 모듈러 모놀리스, 이벤트 발행 레지스트리(JPA) |
| 데이터베이스 | PostgreSQL 18 | |
| 영속성 | Spring Data JPA (Hibernate) | `ddl-auto: validate` — 스키마는 Flyway가 소유 |
| 마이그레이션 | Flyway | `src/main/resources/db/migration`, `V<번호>__<설명>.sql` 형식 |
| 빌드 도구 | Gradle 9.9 (Kotlin DSL, wrapper 포함) | |
| 테스트 | JUnit 5, Testcontainers | 테스트마다 실제 PostgreSQL 컨테이너 사용 |

## 프로젝트 구조

```
src/main/java/kr/seheon/joobjoob/
├── ApiApplication.java      # 루트 패키지 = 애플리케이션
└── <module>/                # 루트 바로 아래 패키지 하나 = 애플리케이션 모듈 하나
    ├── *.java               # 모듈 공개 API (다른 모듈이 참조 가능)
    └── internal/            # 모듈 내부 구현 (다른 모듈에서 참조 금지)
```

- 모듈은 기능(도메인) 단위로 만든다. 예: `feed`, `reader`.
- 모듈 간 통신은 공개 API 호출 또는 `ApplicationEventPublisher` 이벤트로 한다.
  `@ApplicationModuleListener`로 받은 이벤트는 `event_publication` 테이블에 기록되어 실패 시 재시도된다.
- 모듈 경계 위반은 `ModularityTests`가 잡는다 (`ApplicationModules.verify()`).

## 설정과 비밀정보

- `application.yaml`에는 비밀정보를 두지 않는다. DB 접속 정보는 환경변수로만 주입한다.

  | 환경변수 | 예시 |
  | --- | --- |
  | `DATABASE_URL` | `jdbc:postgresql://db:5432/joobjoob` |
  | `DATABASE_USERNAME` | `joobjoob` |
  | `DATABASE_PASSWORD` | (secret) |

  그 밖의 설정도 Spring Boot 규칙대로 환경변수로 덮어쓸 수 있다 (예: `SERVER_PORT=8081`).
- **로컬·테스트**: Testcontainers가 PostgreSQL을 띄우고 `@ServiceConnection`으로 연결한다. 환경변수 설정이 필요 없다.
- **배포**: 위 환경변수가 반드시 필요하다. 없으면 시작 시 실패한다.

## 로컬 실행

필요: JDK 25, Docker (Compose v2).

```bash
./gradlew bootTestRun # Testcontainers로 PostgreSQL을 띄우고 마이그레이션 후 :8080에서 실행
./gradlew bootRun     # DATABASE_* 환경변수로 지정한 DB에 연결
./gradlew test        # 전체 테스트 (Docker 필요)
./gradlew bootJar     # build/libs/api-0.0.1-SNAPSHOT.jar
```

헬스 체크:

```bash
curl localhost:8080/actuator/health            # {"status":"UP", ...}
curl localhost:8080/actuator/health/liveness
curl localhost:8080/actuator/health/readiness
```

## DB 마이그레이션

`src/main/resources/db/migration/V<번호>__<설명>.sql` 형식(Flyway 기본 규칙)으로 추가한다 (예: `V2__create_feed.sql`). 애플리케이션 시작 시 Flyway가 적용하고,
Hibernate가 엔티티와 스키마가 일치하는지 검증한다. 이미 적용된 마이그레이션 파일은 수정하지 않는다.

## 서비스 데이터 모델

[DBML ERD](docs/erd.dbml)를 dbdiagram.io에서 열 수 있다. [V2 마이그레이션](src/main/resources/db/migration/V2__service_data_model.sql)이
PostgreSQL에 사용자·인증·세션, RSS·뉴스레터·구독, 원본 문서의 메타데이터, 소식과 사용자별 소비 상태를 저장한다.
원본 RSS XML과 뉴스레터 MIME은 오브젝트 스토리지에 저장하고 DB에는 참조 키를 기록한다.

챙긴 목록 조회는 인증된 세션의 사용자 ID를 `list_picked_items(user_id)`에 전달한다. `sort_at`은 발행 시각을 우선하고
발행 시각이 없으면 수집 시각을 사용한다. 정렬 방향은 `user_preferences.feed_order`를 따르며, 동률이면 `item_id` 오름차순을 적용한다.

서비스 코드에서 사용자와 기본 설정을 같은 트랜잭션으로 생성하고 뉴스레터 구독과 수신함은 연결된 계정에만 허용한다.
원본 객체 삭제와 출처 삭제 후 고아가 된 개인 소식 정리도 서비스 코드에서 처리한다.

## 배포

`.github/workflows/release-api.yml`이 담당한다.

- `apps/api/**`가 바뀐 PR: `./gradlew build`(테스트 포함) 후 Docker 이미지를 빌드만 한다 (dry-run).
- `main` push / `v*.*.*` 태그: 테스트 후 `ghcr.io/seheon99/joobjoob-api` 이미지를 push·서명하고,
  SSH로 서버의 `JOOBJOOB_API_IMAGE_DIGEST`를 갱신해 `joobjoob-api` compose 서비스를 재시작한다.

```bash
docker build -t joobjoob-api apps/api
```
