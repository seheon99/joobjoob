# joobjoob API

joobjoob의 백엔드 애플리케이션.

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

## 환경변수

| 환경변수 | 예시 |
| --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://db:5432/joobjoob` |
| `DATABASE_USERNAME` | `joobjoob` |
| `DATABASE_PASSWORD` | (secret) |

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
