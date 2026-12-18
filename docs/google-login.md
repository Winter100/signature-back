# 구글 로그인 백엔드

Google Cloud에서 웹 애플리케이션 OAuth 클라이언트를 만들고 로컬에서는
`http://localhost:8080/api/v1/auth/google/callback`을 승인된 리디렉션 URI에 등록합니다.
동의 화면이 테스트 모드라면 브라우저 검증에 사용할 계정을 테스트 사용자로 추가합니다.

## 로컬 실행

루트 `compose.yml`의 PostgreSQL을 `docker compose up -d postgres`로 실행합니다.
Spring Boot 실행 구성에 PostgreSQL 접속 정보와 다음 환경변수를 설정합니다.

| 환경변수 | 값 |
| --- | --- |
| `GOOGLE_OAUTH_ENABLED` | `true` |
| `GOOGLE_OAUTH_CLIENT_ID` | Google Cloud 웹 클라이언트 ID |
| `GOOGLE_OAUTH_CLIENT_SECRET` | Google Cloud 웹 클라이언트 보안 비밀 |
| `GOOGLE_OAUTH_REDIRECT_URI` | `http://localhost:8080/api/v1/auth/google/callback` |
| `SPRING_FLYWAY_ENABLED` | `true` |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | `validate` |
| `APP_AUTH_REFRESH_COOKIE_SECURE` | 로컬 HTTP에서 `false` |
| `FRONTEND_ORIGIN` | `http://localhost:3000` |

프런트엔드 `.env`에는 `NEXT_PUBLIC_GOOGLE_OAUTH_ENABLED=true`를 설정하고 개발 서버를
다시 시작합니다. 로컬에서 백엔드에 직접 요청하는 경우 `NEXT_PUBLIC_API_BASE_URL=http://localhost:8080`을 사용합니다.

Flyway로 초기화한 PostgreSQL DB를 사용합니다. 마이그레이션 검증이 필요하면
`SIGN_GOOGLE_TEST_POSTGRES_URL`, `SIGN_GOOGLE_TEST_POSTGRES_USER`,
`SIGN_GOOGLE_TEST_POSTGRES_PASSWORD`를 테스트 전용 빈 DB로 설정하고
`./gradlew test --tests '*GoogleLoginTests'`를 실행합니다.

## 브라우저 검증

1. `http://localhost:3000/login`에서 Google 계정으로 로그인을 누릅니다.
2. 신규 회원은 백엔드 콜백을 거쳐 프런트의 `/login/google`로 이동합니다. 닉네임을 입력하면
   회원가입과 로그인이 완료됩니다. 새로고침 후에도 유효한 가입 세션이면 입력을 계속할 수 있습니다.
3. 로그아웃한 뒤 같은 구글 계정으로 다시 로그인합니다. 백엔드가 갱신 쿠키를 설정하고
   프런트에서 로그인 상태를 복원합니다. 보호된 요청 화면에서 시작했다면 해당 화면으로 돌아갑니다.

기존 이메일·비밀번호 계정과 이메일이 겹치면 화면에서 해당 로그인 방식을 안내합니다.
가입 세션이 만료되면 구글 인증부터 다시 시작합니다.

운영에서는 `https://<서비스 도메인>/api/v1/auth/google/callback`을 Google Cloud에 등록합니다.
활성화할 때 프런트 이미지를 `--build-arg NEXT_PUBLIC_GOOGLE_OAUTH_ENABLED=true`로 빌드하고
`deploy/.env`에 `GOOGLE_OAUTH_ENABLED=true`와 클라이언트 ID 및 보안 비밀을 설정합니다.
