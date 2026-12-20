# 사인레터 (Signletter) | Backend

크리에이터가 직접 그린 사인을 팬에게 선물하고, 팬이 좋아하는 크리에이터에게 사인을 요청하고 소장할 수 있도록 지원하는 REST API 서버입니다.

Spring Boot를 기반으로 회원 인증, 사인 요청과 선물, 개인 사인 관리, 크리에이터 심사, 이미지 저장 및 서비스 운영 기능을 구현했습니다.

## 목차

- [프로젝트 소개](#프로젝트-소개)
- [기술 스택](#기술-스택)
- [주요 기능](#주요-기능)
- [프로젝트 구조](#프로젝트-구조)
- [백엔드 아키텍처](#백엔드-아키텍처)
- [데이터베이스 설계](#데이터베이스-설계)
- [인증 및 인가](#인증-및-인가)
- [주요 비즈니스 로직](#주요-비즈니스-로직)
- [트랜잭션 및 동시성 제어](#트랜잭션-및-동시성-제어)
- [이미지 저장소](#이미지-저장소)
- [API 명세](#api-명세)
- [예외 처리 및 로깅](#예외-처리-및-로깅)
- [기술적 문제 해결](#기술적-문제-해결)
- [테스트](#테스트)
- [개발 환경](#개발-환경)
- [배포 구조](#배포-구조)

## 프로젝트 소개

팬과 크리에이터 사이의 사인 요청부터 실제 전달, 소장 및 관리까지의 과정을 서버에서 처리합니다. 회원의 역할과 자원 소유권을 검사하며, 여러 요청이 동시에 실행될 때도 사인 요청과 이미지 연결 상태를 일관되게 관리하도록 설계했습니다.

### 주요 구현 특징

- Spring Security 기반 JWT 인증 및 Google OAuth2 신규 가입
- PostgreSQL 유니크 제약조건과 비관적 락을 이용한 중복 처리 방지
- R2 Presigned URL 직접 업로드, 실제 파일 검증 및 이미지 연결
- 외부 저장소 작업과 DB 트랜잭션 경계 분리
- Flyway 기반 데이터베이스 마이그레이션
- 크리에이터 심사 및 역할 변경 이력, 활동 요약과 관리자 기능

## 기술 스택

버전은 [build.gradle](build.gradle), Gradle Wrapper 및 컨테이너 설정에서 확인한 값입니다. Spring Boot가 관리하는 의존성은 해당 BOM의 버전을 사용합니다.

| 기술 | 버전 또는 구성 | 사용 목적 |
| --- | --- | --- |
| Java | 21 | 서비스 구현 |
| Spring Boot | 4.1.2 | 애플리케이션 및 자동 구성 |
| Spring MVC | Boot 관리 | REST API, 입력 바인딩 및 검증 |
| Spring Security | Boot 관리 | 인증, 인가, JWT 및 OAuth2 |
| Spring Data JPA / Hibernate | Boot 관리 | 영속성 관리 및 조회 |
| PostgreSQL | 17 (Compose 기준) | 운영 및 로컬 관계형 DB |
| H2 | Boot 관리 | 개발·테스트용 DB 지원 |
| Flyway | Boot 관리 | DB 스키마 마이그레이션 |
| AWS SDK for Java (S3) | 2.35.0 | Cloudflare R2 연동 |
| Springdoc OpenAPI | 3.2.1 | API 문서 |
| Gradle | 9.9.1 | 의존성 및 빌드 관리 |
| JUnit / Mockito | Boot 관리 | 테스트 |
| Docker / GitHub Actions / Caddy | - | 이미지 발행 및 서비스 실행 |

## 주요 기능

| 사용자 | 기능 |
| --- | --- |
| 방문자 | 회원가입, 로그인, Google 로그인, 공개 크리에이터 및 플랫폼 조회 |
| 로그인 회원 | 사인 요청, 보낸 요청 이력, 받은 사인 조회·수정·삭제, 프로필, 개인 사인 및 대표 사인 관리 |
| 일반 회원 (USER) | 크리에이터 신청, 결과 조회·확인, 신청 취소 |
| 크리에이터 (CREATOR) | 사인 요청 수신·거절·선물, 선물 이력, 배경, 플랫폼 및 요청 수신 설정 |
| 관리자 (ADMIN) | 회원 및 크리에이터 조회, 신청 심사, 역할 변경, 플랫폼 등록·수정·삭제·정렬 |

## 프로젝트 구조

```text
src/
├── main/
│   ├── java/com/project/sign/
│   │   ├── SignApplication.java
│   │   ├── auth/                   # 일반 인증, Google OAuth2, 쿠키, DTO
│   │   ├── security/               # SecurityFilterChain, JWT, 인증 객체
│   │   ├── member/
│   │   │   ├── controller/         # 회원, 크리에이터, 관리자 API
│   │   │   ├── service/            # 회원 및 관리자 비즈니스 로직
│   │   │   ├── entities/           # 회원, 신청, 플랫폼, 활동 이력
│   │   │   ├── repository/
│   │   │   └── dtos/
│   │   ├── sign/
│   │   │   ├── controller/         # 요청, 선물, 개인 사인, 배경 API
│   │   │   ├── service/
│   │   │   ├── entities/
│   │   │   ├── repository/
│   │   │   └── dtos/
│   │   ├── storage/
│   │   │   ├── config/             # R2 클라이언트 구성
│   │   │   ├── controller/
│   │   │   ├── service/            # 업로드, 연결, 이미지 읽기·정리
│   │   │   ├── entities/
│   │   │   ├── repository/
│   │   │   └── dtos/
│   │   ├── logging/                # 커밋 후 이벤트 기록
│   │   └── health/                 # 상태 확인
│   └── resources/
│       ├── application.yaml
│       ├── application-prod.yaml
│       └── db/migration/           # Flyway SQL
└── test/java/com/project/sign/      # 인증·도메인·저장소 테스트
database/                           # DB 관련 보조 자료
deploy/                             # 운영 Compose 및 Caddy 설정
docs/                               # 상세 기술 문서 및 README 이미지
.github/workflows/                  # 컨테이너 이미지 발행
```

도메인별로 패키지를 구성하고 각 도메인 내부에서 API, 서비스, 엔티티, Repository 및 DTO를 관리합니다. 인증과 저장소는 공용 구성으로 여러 도메인에서 사용합니다.

## 백엔드 아키텍처

![백엔드 아키텍처](docs/images/backend-architecture.png)

- SecurityFilterChain에서 공개 경로와 인증 필요 경로를 판단하고 Bearer 토큰을 처리합니다.
- Controller는 요청 JSON, 경로 변수 및 인증 객체를 읽고 DTO의 유효성을 확인합니다.
- Service는 역할, 소유권, 상태 전이, 데이터 변경 조건과 트랜잭션을 관리합니다.
- Repository는 Spring Data JPA의 조회 및 변경 쿼리를 실행합니다.
- Hibernate 영속성 컨텍스트에서 관리하는 엔티티의 변경은 트랜잭션 flush 과정에서 DB에 반영됩니다. 명시적인 변경 쿼리는 해당 Repository 호출에서 실행됩니다.
- 이미지 작업은 storage 서비스가 AWS S3 SDK를 이용해 R2와 통신합니다.

관련 코드: [SecurityConfig](src/main/java/com/project/sign/security/SecurityConfig.java), [SignController](src/main/java/com/project/sign/sign/controller/SignController.java), [SignService](src/main/java/com/project/sign/sign/service/SignService.java), [R2Storage](src/main/java/com/project/sign/storage/service/R2Storage.java)

## 데이터베이스 설계

![데이터베이스 ERD](docs/images/backend-erd.png)

ERD는 Flyway V1~V3의 12개 테이블을 기준으로 작성했습니다. 실선은 SQL에 정의된 외래 키 관계를 나타냅니다. 점선은 ID 또는 이미지 키를 통해 코드에서 연결하는 논리적 관계입니다. 그림의 컬럼은 주요 식별자와 관계 및 제약조건을 중심으로 표시합니다.

| 테이블 | 역할 |
| --- | --- |
| members | 로그인 방식, 역할, 프로필, 계정 상태 |
| creator_apply | 크리에이터 신청 및 처리 이력 |
| creator_role_change | 역할 변경 이력 및 관리자 정보 |
| member_activity | 회원 활동 기록 |
| platform | 플랫폼 정보, 표시 순서 및 마크 이미지 |
| member_creator_platforms | 회원과 플랫폼의 연결 |
| sign_request | 팬이 크리에이터에게 보낸 요청 |
| signature | 선물한 사인, 작성자 스냅샷과 현재 소유자 |
| personal_signature | 개인 사인, 대표 여부 및 획 기록 |
| signature_background | 저장한 배경 디자인 |
| storage_image_upload | 이미지 업로드 검증 및 연결 상태 |
| storage_image_delete | 삭제 예약 및 실패 재시도 정보 |

### 관계와 데이터 정합성

선물 사인은 작성자 ID와 작성자 닉네임을 보존하고, 현재 소유자는 Member 연관관계로 관리합니다. 사인 요청에는 팬과 크리에이터의 회원 관계가 있습니다. 플랫폼은 회원과 연결 테이블을 통해 다대다 관계를 표현합니다.

| 제약조건 | 목적 |
| --- | --- |
| members.email / google_sub UNIQUE | 로그인 식별자 중복 방지 |
| sign_request(fan_id, creator_id, request_at) UNIQUE | 팬과 크리에이터 사이의 일일 중복 요청 방지 |
| personal_signature(owner_id, representative) UNIQUE | 회원별 대표 사인 한 개 유지. 대표가 아닌 값은 NULL 사용 |
| member_creator_platforms(member_id, platform_id) UNIQUE | 중복 플랫폼 연결 방지 |
| 이미지 키 UNIQUE 및 업로드 상태 CHECK | 이미지 연결 및 상태 데이터 제약 |

활동 최근 이력, 개인 사인, 보낸 선물, 신청 상태, 만료 업로드 및 삭제 예정 데이터에 조회용 인덱스를 둡니다. 실제 쿼리 성능은 데이터 규모와 실행 계획에 따라 확인할 수 있습니다.

### 마이그레이션

| 버전 | 내용 |
| --- | --- |
| V1 | 기본 테이블, 제약조건 및 인덱스 |
| V2 | 사인 배경 테이블 |
| V3 | Google subject, 비밀번호 nullable 및 로그인 방식 CHECK |

운영 프로파일에서 Flyway를 활성화하고 Hibernate `ddl-auto: validate`로 엔티티와 DB 스키마의 일치 여부를 검사합니다. 배포된 마이그레이션 이후의 스키마 변경은 새 버전 SQL로 관리합니다.

관련 코드: [V1](src/main/resources/db/migration/V1__initial_schema.sql), [V2](src/main/resources/db/migration/V2__signature_background.sql), [V3](src/main/resources/db/migration/V3__google_login.sql), [Signature](src/main/java/com/project/sign/sign/entities/Signature.java)

## 인증 및 인가

### 이메일 로그인과 JWT

![JWT 인증 및 갱신 흐름](docs/images/backend-jwt.png)

1. 회원가입 시 PasswordEncoder로 비밀번호를 해시 처리하여 회원을 저장합니다.
2. 로그인 요청은 AuthController에서 DTO 검증 후 AuthService로 전달됩니다.
3. AuthenticationManager의 DaoAuthenticationProvider가 MemberDetailsService로 회원을 조회하고 PasswordEncoder로 입력 비밀번호를 검증합니다.
4. 인증에 성공하면 JwtTokenService가 액세스 토큰과 갱신 토큰을 발급합니다.
5. 액세스 토큰 및 회원 정보는 JSON 응답으로 반환하며 갱신 토큰은 HttpOnly 쿠키로 전달합니다.
6. 보호된 API 요청은 Spring Security의 Resource Server가 JWT를 검증하고 역할 정보를 권한으로 변환합니다.

| 항목 | 구성 |
| --- | --- |
| 서명 알고리즘 | HS256 |
| 액세스 토큰 수명 | 15분 |
| 갱신 토큰 수명 | 7일 |
| 토큰 검증 | 종류, 서명, 발급자, audience, 유효 기간 등 |
| 갱신 쿠키 | HttpOnly, 기본 Secure, SameSite=None 또는 Lax, /api/v1/auth/refresh 경로 |
| 일반 API 세션 | STATELESS |

액세스 토큰과 갱신 토큰은 별도의 서명 키와 토큰 종류를 사용합니다. Refresh 요청은 쿠키의 토큰을 검증하고 삭제되지 않은 회원과 현재 역할을 조회하여 새 액세스 토큰을 발급합니다. 현재 Refresh 흐름은 갱신 토큰을 회전시키지 않습니다. 로그아웃은 갱신 쿠키를 만료시킵니다.

관련 코드: [AuthService](src/main/java/com/project/sign/auth/AuthService.java), [MemberDetailsService](src/main/java/com/project/sign/security/MemberDetailsService.java), [JwtConfig](src/main/java/com/project/sign/security/JwtConfig.java), [RefreshCookie](src/main/java/com/project/sign/auth/RefreshCookie.java), [로그인 상세 흐름](docs/login-flow.md)

### Google OAuth2

![Google OAuth2 로그인 및 가입 흐름](docs/images/backend-google.png)

Google 인증은 별도의 SecurityFilterChain에서 처리합니다. OAuth2 요청 상태는 세션에 보관하며 인증 결과에서 검증된 OIDC 사용자 정보를 사용합니다.

- Google subject가 이미 연결된 활성 회원은 서비스 로그인 쿠키를 발급합니다.
- 신규 사용자는 이메일 검증 및 기존 이메일 충돌 확인을 거칩니다.
- 가입 대기 정보는 세션에 최대 5분 동안 보관하고, 닉네임 가입 화면에서 CSRF 토큰을 조회합니다.
- 가입 완료 요청은 CSRF 검증 후 세션의 가입 정보와 사용자가 입력한 닉네임으로 회원을 생성합니다.
- Google subject 및 이메일의 제약조건과 세션 동기화로 가입 충돌을 처리합니다.
- 기존 이메일 계정의 자동 연결을 허용하지 않으며 Google에서 발급받은 토큰은 별도로 저장하지 않습니다.

관련 코드: [GoogleAuthSecurity](src/main/java/com/project/sign/auth/GoogleAuthSecurity.java), [GoogleAuthController](src/main/java/com/project/sign/auth/GoogleAuthController.java), [Google 로그인 설정](docs/google-login.md)

### 역할과 자원 권한

SecurityConfig는 공개 GET 및 인증 POST 경로를 지정하며 관리자 경로는 ADMIN 권한을 요구합니다. 크리에이터 설정 및 배경 등에는 메서드 단위 권한 검사도 적용합니다. 사인 요청 처리, 보관함, 이미지 조회 등은 서비스에서 실제 요청 당사자 또는 소유자를 검사합니다.

일반 API 경로의 CSRF 예외 설정과 Google 가입 전용 CSRF 검증을 구분합니다. CORS는 FRONTEND_ORIGIN 및 개발 환경의 localhost 주소를 기준으로 구성합니다.

## 주요 비즈니스 로직

### 1. 사인 요청

![사인 요청 처리](docs/images/backend-request.png)

SignService.signRequest는 JWT에서 얻은 팬 ID와 대상 크리에이터 ID를 사용합니다.

1. 자기 자신에게 요청하는 경우를 거부합니다.
2. 대상 회원을 비관적 락으로 조회하고 활성 상태, CREATOR 역할, 사인 수신 설정을 확인합니다.
3. 명시한 수신 이름이 없으면 팬 닉네임을 사용하고 날짜는 Asia/Seoul 기준으로 계산합니다.
4. Repository의 insertIfAbsent로 PENDING 요청을 삽입합니다. 같은 팬·크리에이터·날짜 조합이 존재하면 추가 행을 생성하지 않습니다.
5. 새 요청이 삽입되면 커밋 후 이벤트를 기록합니다. 컨트롤러는 201 응답을 반환합니다.

예를 들어 팬 10번이 크리에이터 20번에게 같은 날짜에 두 번 요청하면 DB 유니크 제약조건에 의해 해당 조합의 요청은 한 개로 유지됩니다. 요청을 거절한 이후에도 같은 날의 중복 기준은 유지됩니다.

관련 코드: [SignService](src/main/java/com/project/sign/sign/service/SignService.java), [SignRequestRepository](src/main/java/com/project/sign/sign/repository/SignRequestRepository.java)

### 2. 사인 선물 및 거절

![사인 선물 및 트랜잭션 경계](docs/images/backend-gift.png)

선물 API는 이미 검증된 이미지 키를 요청받습니다.

- 첫 번째 트랜잭션에서 활성 크리에이터 여부, 요청 당사자와 PENDING 상태를 확인합니다.
- 트랜잭션 밖에서 SignatureImageStorage.prepare로 업로드 소유자, 목적, 상태, 만료 시각을 확인하고 R2 이미지를 영구 경로로 준비합니다.
- 두 번째 트랜잭션에서 회원과 요청 행을 잠그고 최신 상태를 재검증합니다.
- 이미지 업로드를 ATTACHED로 변경하고 팬을 소유자로 하는 Signature를 저장하며 요청 상태를 RESOLVE로 변경합니다.

요청 거절도 같은 회원 및 요청 잠금 순서로 PENDING 상태를 확인하고 REJECT로 바꿉니다. 이미 처리된 요청은 409로 응답합니다.

| 이전 상태 | 동작 | 이후 상태 |
| --- | --- | --- |
| PENDING | 선물 완료 | RESOLVE |
| PENDING | 거절 | REJECT |

관련 코드: [SignService](src/main/java/com/project/sign/sign/service/SignService.java), [SignatureImageStorage](src/main/java/com/project/sign/storage/service/SignatureImageStorage.java), [SignRequest](src/main/java/com/project/sign/sign/entities/SignRequest.java)

### 3. 개인 사인 및 보관함

개인 사인은 소유자, 이미지 키, 제목, 설명, 대표 여부 및 획 기록을 저장합니다. 저장할 때 선물 사인과 같은 이미지 준비 및 연결 서비스를 이용합니다. 대표 사인 지정 시 소유자 행을 잠그고 기존 대표를 해제한 뒤 선택한 사인을 지정합니다.

받은 사인의 목록과 이미지는 소유자 기준으로 조회하며, 설명 또는 공개 설정 수정과 삭제에는 소유자 확인을 적용합니다. 선물한 사인 목록과 상세 이미지는 작성자 기준으로 조회하고, 이미지 읽기 과정에서 해당 사인의 접근 범위를 확인합니다.

관련 코드: [PersonalSignatureService](src/main/java/com/project/sign/sign/service/PersonalSignatureService.java), [SentGiftQueryService](src/main/java/com/project/sign/sign/service/SentGiftQueryService.java), [SignatureBackgroundService](src/main/java/com/project/sign/sign/service/SignatureBackgroundService.java)

### 4. 크리에이터 및 관리자

일반 회원은 크리에이터 신청을 만들고 진행 상태와 처리 결과를 확인할 수 있습니다. 신청의 상태는 PENDING, ACCEPTED, REJECTED, CANCELED로 관리합니다.

관리자는 신청을 열람·심사하고 승인 또는 반려를 처리하며 회원 역할을 변경할 수 있습니다. 권한 변경 이력에 이전·다음 역할과 변경 사유 및 관리자 정보를 보관합니다. 플랫폼 등록·수정·삭제 및 순서 변경도 관리자 API에서 관리합니다.

관련 코드: [CreatorApplicationService](src/main/java/com/project/sign/member/service/CreatorApplicationService.java), [AdminCreatorApplicationService](src/main/java/com/project/sign/member/service/AdminCreatorApplicationService.java), [AdminCreatorService](src/main/java/com/project/sign/member/service/AdminCreatorService.java), [AdminPlatformService](src/main/java/com/project/sign/member/service/AdminPlatformService.java)

## 트랜잭션 및 동시성 제어

| 고려 사항 | 구현 |
| --- | --- |
| 일일 사인 요청 중복 | 유니크 제약조건 및 insertIfAbsent |
| 선물과 거절의 동시 실행 | 회원 및 요청에 PESSIMISTIC_WRITE 잠금, PENDING 재검사 |
| 대표 사인 동시 변경 | 소유자 행 잠금과 DB 유니크 제약조건 |
| 이미지 키의 중복 연결 | 소유자·목적·만료·VERIFIED 조건을 포함한 상태 변경 쿼리 |
| 관리자 심사 및 플랫폼 변경 | 대상 엔티티의 잠금과 상태 확인 |
| DB 롤백 이후 성공 로그 | CommitLog의 트랜잭션 완료 콜백 |

비관적 락은 DB에서 대상 행의 변경을 직렬화하는 방식입니다. 선물과 거절이 동시에 들어오면 먼저 완료된 트랜잭션이 상태를 변경하고, 이후 요청은 최신 상태를 읽어 처리 가능 여부를 재확인합니다.

선물 처리에서 Spring의 TransactionTemplate을 사용해 DB 트랜잭션을 명시적으로 구분합니다. 외부 R2 작업 이후 다시 시작하는 트랜잭션에서는 이전 영속성 컨텍스트의 요청과 회원 객체를 detach하여 최신 행을 조회합니다. 최종 트랜잭션의 이미지 연결, 사인 저장, 요청 상태 변경은 함께 커밋 또는 롤백됩니다.

R2 이미지 복사와 DB 커밋은 서로 다른 시스템의 작업입니다. DB 저장 실패 후 남을 수 있는 영구 이미지에 대해서는 일정 시간이 지난 미참조 이미지 정리 작업이 수행됩니다.

관련 코드: [SignService](src/main/java/com/project/sign/sign/service/SignService.java), [ImageUploadRepository](src/main/java/com/project/sign/storage/repository/ImageUploadRepository.java), [CommitLog](src/main/java/com/project/sign/logging/CommitLog.java)

## 이미지 저장소

![이미지 생명주기](docs/images/backend-storage.png)

### 업로드 및 연결

브라우저가 R2에 직접 업로드할 수 있도록 Presigned URL을 발급합니다. 서버는 이미지의 용도별 권한, 타입 및 크기를 검사합니다.

| 용도 | 허용 형식 | 최대 크기 |
| --- | --- | --- |
| SIGNATURE | PNG | 5MB |
| PROFILE | PNG, JPEG | 5MB |
| PLATFORM_MARK | PNG, JPEG | 512KB |

1. 요청 정보를 검증하고 업로드 키, 소유자, 용도, 파일 메타데이터, 만료 시각을 저장합니다. 업로드 기록의 사용 기한은 발급 시점부터 30분입니다. 실제 URL 만료는 응답의 expiresAt을 기준으로 사용합니다.
2. 브라우저는 발급 URL과 지정된 Content-Type, If-None-Match 헤더를 사용해 R2에 파일을 직접 전송합니다.
3. 완료 API는 실제 저장소 객체의 메타데이터를 검증하며 플랫폼 마크의 파일 형식도 검사합니다. 검증 완료 상태를 기록합니다.
4. 도메인 저장 시 영구 경로로 이미지를 준비하고, 트랜잭션 안에서 VERIFIED 기록을 ATTACHED로 갱신합니다.

### 삭제 및 정리

프로필이나 플랫폼 이미지가 교체되면 기존 이미지의 삭제 예약을 도메인 변경 트랜잭션에 함께 기록합니다. 한국 시간 자정에 삭제 예정 대상을 처리하고 실패 시 재시도 정보를 유지합니다. 삭제 전 해당 이미지가 여전히 참조되는지 확인합니다.

발급 후 2일이 지난 미연결 업로드 기록의 정리 및 오래된 미참조 영구 이미지 탐색 작업도 실행됩니다. 임시 객체의 수명 주기 설정은 R2 운영 구성에 따릅니다.

관련 코드: [ImageUploadService](src/main/java/com/project/sign/storage/service/ImageUploadService.java), [MemberImageStorage](src/main/java/com/project/sign/storage/service/MemberImageStorage.java), [SignatureImageStorage](src/main/java/com/project/sign/storage/service/SignatureImageStorage.java), [R2 설정 상세](docs/storage-r2.md)

## API 명세

아래는 주요 REST API입니다. 경로는 실제 Controller의 매핑을 기준으로 표기하며 `{id}` 등의 값은 대상 식별자입니다. API 접근 권한은 필터 체인과 서비스의 역할·소유권 검사에 따릅니다.

### 인증 및 회원

| Method | Path | 기능 |
| --- | --- | --- |
| POST | /api/v1/auth/register | 회원가입 |
| POST | /api/v1/auth/login | 이메일 로그인 |
| POST | /api/v1/auth/refresh | 액세스 토큰 재발급 |
| POST | /api/v1/auth/refresh/logout | 갱신 쿠키 만료 |
| GET | /api/v1/auth/google/authorization/google | Google 인증 시작 |
| GET | /api/v1/auth/google/callback | OAuth2 콜백 필터 |
| GET | /api/v1/auth/google/signup | 가입 상태 및 CSRF 토큰 조회 |
| POST | /api/v1/auth/google/complete | 닉네임 가입 완료 |
| GET, PUT | /api/v1/member/profile | 프로필 조회·수정 |
| GET | /api/v1/member/simple, /api/v1/member/summary | 회원 정보 및 활동 요약 |
| GET | /api/v1/member/allow/creators, /api/v1/member/allow/creators/page, /api/v1/member/allow/creators/{creatorId} | 공개 크리에이터 조회 |
| GET, POST | /api/v1/member/creator | 크리에이터 신청 조회·등록 (USER) |
| PUT | /api/v1/member/creator/{applicationId}/cancel, /api/v1/member/creator/{applicationId}/acknowledgement | 신청 취소·결과 확인 |
| POST | /api/v1/member/creator/sign | 요청 수신 설정 (CREATOR) |
| GET, PUT | /api/v1/member/creator/platforms | 플랫폼 목록 및 크리에이터 설정 |
| GET | /api/v1/member/creator/platforms/me | 내 플랫폼 (CREATOR) |
| GET | /api/v1/member/profile-images/{key}, /api/v1/member/platform-images/{key} | 공개 이미지 |

### 사인 및 저장소

| Method | Path | 기능 |
| --- | --- | --- |
| POST | /api/v1/sign/request/{id} | 팬의 사인 요청 |
| GET | /api/v1/sign/request/{id}/today | 오늘 보낸 요청 |
| GET | /api/v1/sign/request?status=PENDING | 받은 요청 |
| GET | /api/v1/sign/request/fan, /api/v1/sign/request/fan/history | 보낸 요청 |
| POST | /api/v1/sign/request/{requestId}/gift | 사인 선물 |
| PUT | /api/v1/sign/request/{requestId}/reject | 요청 거절 |
| GET | /api/v1/sign/gift | 받은 사인 목록 |
| GET | /api/v1/sign/{id}/image | 받은 사인 이미지 |
| PUT, DELETE | /api/v1/sign/{id} | 받은 사인 수정·삭제 |
| GET | /api/v1/sign/gifts/sent, /api/v1/sign/gifts/sent/{id}, /api/v1/sign/gifts/sent/{id}/image | 보낸 선물 목록·상세·이미지 |
| GET, POST | /api/v1/me/signatures | 개인 사인 목록·저장 |
| GET, PUT, DELETE | /api/v1/me/signatures/{id} | 개인 사인 상세·수정·삭제 |
| GET | /api/v1/me/signatures/{id}/image | 개인 사인 이미지 |
| PUT, DELETE | /api/v1/me/signatures/{id}/representative | 대표 사인 설정·해제 |
| GET, POST | /api/v1/me/signature-backgrounds | 배경 조회·저장 |
| PUT, DELETE | /api/v1/me/signature-backgrounds/{id} | 배경 수정·삭제 |
| POST | /api/v1/storage/uploads | 업로드 URL 발급 |
| POST | /api/v1/storage/uploads/{key}/complete | 업로드 검증 완료 |

### 관리자

다음 API 그룹은 ADMIN 권한이 필요합니다.

| Method | Path | 기능 |
| --- | --- | --- |
| GET | /api/v1/admin/users, /api/v1/admin/users/{id} | 회원 목록·상세 |
| GET | /api/v1/admin/creators, /api/v1/admin/creators/{id}, /api/v1/admin/creators/{id}/approval, /api/v1/admin/creators/{id}/role-changes | 크리에이터 정보 및 변경 이력 |
| PUT | /api/v1/admin/creators/{id}/role | 크리에이터 역할 변경 |
| GET | /api/v1/admin/creator-applications, /api/v1/admin/creator-applications/{id}, /api/v1/admin/creator-applications/unread-count | 신청 조회 및 미열람 수 |
| PUT | /api/v1/admin/creator-applications/{id}/viewed, /api/v1/admin/creator-applications/{id}/decision | 열람 및 심사 |
| GET, POST | /api/v1/admin/platforms | 플랫폼 목록·등록 |
| PUT, DELETE | /api/v1/admin/platforms/{id} | 플랫폼 수정·삭제 |
| PUT, DELETE | /api/v1/admin/platforms/{id}/image | 플랫폼 마크 설정·삭제 |
| PUT | /api/v1/admin/platforms/order | 플랫폼 순서 변경 |

관련 코드: [인증 Controller](src/main/java/com/project/sign/auth/AuthController.java), [회원 Controller](src/main/java/com/project/sign/member/controller/MemberController.java), [사인 Controller](src/main/java/com/project/sign/sign/controller/SignController.java), [개인 사인 Controller](src/main/java/com/project/sign/sign/controller/PersonalSignatureController.java), [관리자 Controller 패키지](src/main/java/com/project/sign/member/controller)

## 예외 처리 및 로깅

Bean Validation으로 입력값을 검증하고 인증 및 도메인 예외를 HTTP 응답으로 변환합니다.

| HTTP 상태 | 대표 상황 |
| --- | --- |
| 400 | 잘못된 요청, 입력 형식 또는 자기 자신에게 사인 요청 |
| 401 | 인증 실패 또는 유효하지 않은 토큰 |
| 403 | 역할 또는 자원 접근 권한 없음 |
| 404 | 회원, 요청, 이미지 등 조회 대상 없음 |
| 409 | 이미 처리된 요청, 가입 충돌 |
| 410 | 이미지 업로드 사용 기한 만료 |
| 422 | 사용할 수 없는 이미지 키 또는 이미지 형식 |
| 503 | 사인 이미지 저장소 사용 불가 |

SecurityConfig는 인증·인가 실패를 JSON 오류로 반환합니다. AuthExceptionHandler와 SignExceptionHandler는 도메인별 오류를 처리하며, ResponseStatusException을 사용하는 서비스 경로도 있습니다. 세부 응답 형식은 각 처리기와 API를 기준으로 확인합니다.

사인 요청 등록, 선물 완료, 요청 거절, 크리에이터 심사, 역할 변경, 저장소 삭제 실패 등 주요 이벤트를 구조화한 메시지로 기록합니다. CommitLog는 트랜잭션 동기화 콜백에 성공 로그를 등록하여 커밋 이후에 기록합니다.

관련 코드: [AuthExceptionHandler](src/main/java/com/project/sign/auth/AuthExceptionHandler.java), [SignExceptionHandler](src/main/java/com/project/sign/sign/SignExceptionHandler.java), [CommitLog](src/main/java/com/project/sign/logging/CommitLog.java)

## 기술적 문제 해결

| 구현상 고려 사항 | 적용한 방식 |
| --- | --- |
| 토큰 종류 혼용 | 별도 JWT 키, audience 및 토큰 종류 검증 |
| Google 신규 가입 충돌 | 검증된 subject, 이메일 제약조건, 단기 세션과 CSRF |
| 동일 날짜 중복 요청 | 한국 시간 날짜 계산, 유니크 제약조건과 조건부 삽입 |
| 같은 요청에 대한 동시 선물·거절 | 동일한 잠금 순서 및 최신 상태 재검증 |
| 외부 저장소 작업 후 DB 상태 변경 | R2 준비와 최종 DB 트랜잭션 구분 |
| 동일 업로드 키 재사용 | 조건부 상태 변경 쿼리 |
| 프로필 변경 후 기존 이미지 삭제 실패 | 삭제 예약, 참조 확인, 재시도 기록 |
| DB 변경 중 실패와 로그 불일치 | 커밋 이후 이벤트 기록 |
| 운영 스키마 관리 | Flyway 및 Hibernate validate |

내용은 저장소의 구현에 근거합니다. 실제 성능 향상 수치와 운영 장애 감소율은 별도의 측정 결과가 필요한 항목입니다.

## 개발 환경

### 실행

Java 21과 프로젝트의 Gradle Wrapper를 사용합니다.

```powershell
.\gradlew.bat bootRun
```

기본 API 서버는 8080번 포트를 사용합니다. 실행 전에 로컬 DB 및 인증 설정을 준비합니다. 기본 프로파일은 dev입니다. Git에서 제외되는 `application-dev.yaml` 또는 `application-dev.yml`에 로컬 환경 설정을 관리할 수 있습니다.

### 환경변수 및 설정

| 변수 또는 설정 | 용도 |
| --- | --- |
| SPRING_PROFILES_ACTIVE | dev 또는 prod |
| SPRING_DATASOURCE_URL | JDBC 연결 주소 (예: jdbc:postgresql://localhost:5432/sign) |
| SPRING_DATASOURCE_USERNAME / PASSWORD | DB 인증정보 |
| FRONTEND_ORIGIN | 프론트엔드 HTTP 또는 HTTPS Origin |
| JWT_ACCESS_SECRET_BASE64 / JWT_REFRESH_SECRET_BASE64 | 서로 다른 JWT 서명 키 |
| app.auth.refresh-cookie-secure | 로컬 HTTP 사용 시 쿠키 정책 조정 |
| GOOGLE_OAUTH_ENABLED | Google OAuth 활성화 여부 |
| GOOGLE_OAUTH_CLIENT_ID / CLIENT_SECRET / REDIRECT_URI | Google 인증 설정 |
| STORAGE_R2_ACCOUNT_ID | R2 계정 식별자 |
| storage.r2.bucket | 프로필 및 플랫폼 마크 버킷 |
| STORAGE_R2_ACCESS_KEY_ID / SECRET_ACCESS_KEY | 기본 R2 자격 증명 |
| STORAGE_R2_SIGNATURE_BUCKET | 사인 전용 버킷 설정 |
| STORAGE_R2_SIGNATURE_ACCESS_KEY_ID / SECRET_ACCESS_KEY | 사인 버킷 인증정보 |

JWT 키는 Base64 디코딩 후 각각 최소 32바이트이고 서로 달라야 합니다. 로컬 로그인, Google OAuth 및 R2 설정의 구체적인 구성은 [로그인 흐름](docs/login-flow.md), [Google 로그인](docs/google-login.md), [R2 업로드 설정](docs/storage-r2.md)을 참고합니다.

기본 application.yaml에서는 Flyway 및 OpenAPI 기능이 비활성화되어 있습니다. 개발용 API 문서를 사용하려면 로컬 설정에서 springdoc의 API 문서·Swagger UI 활성화를 지정할 수 있으며, 보안 설정에서 dev & !prod 프로파일에 한해 문서 경로 접근을 허용합니다.

## 배포 구조

![백엔드 배포 구조](docs/images/backend-deployment.png)

[Dockerfile](Dockerfile)은 Java 21 JDK 이미지로 Gradle bootJar를 빌드한 후 JRE 이미지에서 애플리케이션 JAR를 실행합니다. 실행 사용자는 10001이며 서비스 포트는 8080입니다.

[GitHub Actions](.github/workflows/publish-image.yml)는 main 변경 또는 수동 실행 시 ARM64 이미지를 GHCR에 발행합니다. 커밋 SHA 및 latest 태그를 사용하고 두 태그의 Digest를 비교합니다.

[운영 Compose](deploy/compose.yaml)는 Caddy, 프론트엔드, 백엔드 및 PostgreSQL 컨테이너 구성을 정의합니다. Caddy는 /api/v1/* 요청을 백엔드로 전달하고 나머지 요청을 프론트엔드로 전달합니다. PostgreSQL 영속 데이터는 명명 볼륨에서 관리하며, 이미지 저장은 Cloudflare R2와 연동합니다.