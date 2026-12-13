# 이메일 로그인 요청 한 건을 끝까지 따라가기

로그인할 때 회원을 찾는 코드는 [MemberDetailsService](../src/main/java/com/project/sign/security/MemberDetailsService.java)에 있습니다. 비밀번호를 비교하는 코드는 Spring Security의 `DaoAuthenticationProvider`에 있습니다. 둘을 연결하는 호출이 [AuthService](../src/main/java/com/project/sign/auth/AuthService.java)의 `memberAuthentication.authenticate(credentials)`입니다.

아래에서 이메일 `MEMBER@example.com`, 비밀번호 `test-password`, 회원 ID `42`를 예로 사용합니다. ID와 비밀번호는 설명용이고, SQL은 조회 조건을 보여 주는 간단한 예시입니다.

## 0. 요청이 오기 전에 Spring이 준비하는 것

**빈**은 Spring이 만들어 관리하는 자바 객체입니다. **주입**은 어느 객체가 필요로 하는 다른 객체를 Spring이 생성자나 설정 메서드의 인자로 전달하는 일입니다.

| 준비되는 객체 | 언제, 어떻게 연결되나요? |
| --- | --- |
| `MemberRepository` | Spring Data JPA가 인터페이스를 바탕으로 실행 객체를 만들고, 메서드 이름에서 이메일과 삭제일 조건을 해석합니다. 이때 로그인할 회원은 아직 조회하지 않습니다. |
| `MemberDetailsService` | Spring이 `@Service`를 발견하고 저장소를 생성자에 전달합니다. 현재 코드의 `@RequiredArgsConstructor`는 이 생성자를 Lombok이 컴파일할 때 만들어 달라는 표시입니다. |
| `AuthenticationManager` | [SecurityConfig](../src/main/java/com/project/sign/security/SecurityConfig.java)의 `memberAuthentication()`이 조회 서비스와 비밀번호 인코더를 받아 `DaoAuthenticationProvider`를 만들고, 이를 `ProviderManager`에 연결합니다. |
| `JwtEncoder`와 `JwtDecoder` | [JwtConfig](../src/main/java/com/project/sign/security/JwtConfig.java)가 환경변수의 서명 키를 읽어 JWT 발급과 검증에 사용할 객체를 준비합니다. |
| `AuthController`와 `AuthService` | Spring이 두 객체를 등록합니다. 컨트롤러는 서비스를 받고, 서비스는 인증 관리자와 토큰 발급 객체를 받습니다. Spring MVC는 `@PostMapping`을 읽어 어떤 요청을 컨트롤러 메서드에 연결할지 등록합니다. |

## 1. 브라우저가 로그인 요청을 보냅니다

```http
POST /api/v1/auth/login HTTP/1.1
Content-Type: application/json

{"email":"MEMBER@example.com","password":"test-password"}
```

요청은 컨트롤러에 도착하기 전에 **보안 필터 체인**을 지나갑니다. 필터는 요청을 앞에서 검사하고 다음 처리 단계로 넘기는 코드입니다. `SecurityConfig`는 이 경로의 `POST`를 `permitAll()`로 열어 두므로, 위처럼 Bearer 헤더가 없는 요청도 컨트롤러로 갈 수 있습니다. 요청에 잘못된 Bearer 토큰을 함께 보내면 토큰 검증 필터가 먼저 거부할 수 있습니다.

## 2. Spring MVC가 JSON을 읽고 입력을 검사합니다

Spring MVC의 `DispatcherServlet`은 요청을 받아 등록된 `AuthController.login()`을 찾습니다. 메서드를 호출하기 전에 `@RequestBody`가 붙은 인자를 준비합니다. JSON을 읽는 변환기(Jackson)가 `LoginRequest` 객체를 만들고, 입력 검사기(Bean Validation)가 `@Valid`를 보고 `@NotBlank`와 `@Email` 조건을 검사합니다.

[LoginRequest](../src/main/java/com/project/sign/auth/dto/LoginRequest.java)의 `@BcryptPasswordLength`도 이때 실행됩니다. 비밀번호를 UTF-8 바이트 배열로 바꾸어 BCrypt의 72바이트 한도를 확인합니다. 예를 들어 한글 `가` 25자는 UTF-8에서 75바이트입니다. 이 단계의 검사는 메모리에서 이루어집니다. JSON 변환이나 필드 검사가 실패하면 [AuthExceptionHandler](../src/main/java/com/project/sign/auth/AuthExceptionHandler.java)가 `400 Bad Request`를 반환하고, 컨트롤러 메서드 본문에는 진입하지 않습니다.

## 3. AuthService가 인증을 시작합니다

`AuthController`는 `authService.login(email, password)`를 호출합니다. [AuthService](../src/main/java/com/project/sign/auth/AuthService.java)는 `Locale.ROOT`를 사용해 시스템 언어와 관계없이 이메일을 소문자로 바꾸고, 두 값을 `UsernamePasswordAuthenticationToken.unauthenticated(...)`에 전달합니다.

이때 이름에 `Token`이 들어가는 객체는 **인증 전 요청을 담는 자바 객체**입니다. 이메일은 사용자를 식별하는 값인 `principal`, 입력 비밀번호는 확인에 쓰는 값인 `credentials`에 들어갑니다. 이 객체를 만드는 시점에는 아직 조회나 비교가 이루어지지 않았습니다.

```text
AuthService.login()
  → ProviderManager.authenticate()
    → DaoAuthenticationProvider의 상위 클래스 authenticate()
      → DaoAuthenticationProvider.retrieveUser()
        → MemberDetailsService.loadUserByUsername()
```

`ProviderManager`는 받은 인증 객체를 처리할 수 있는 담당자(Provider)를 찾습니다. 현재 인증 관리자에는 `DaoAuthenticationProvider` 하나를 등록했습니다. 이 담당자가 0단계에서 받아 둔 서비스의 `loadUserByUsername()`를 호출합니다. 메서드 이름은 `username`이지만, 실제 인자로 들어가는 값은 정규화된 이메일 `member@example.com`입니다.

## 4. MemberDetailsService가 DB에서 회원을 한 번 조회합니다

`loadUserByUsername()`의 첫 줄에서 [MemberRepository](../src/main/java/com/project/sign/member/MemberRepository.java)의 `findByEmailAndDeletedAtIsNull(email)`을 호출합니다. **이 호출이 이 흐름에서 실제 DB 조회를 일으킵니다.** Spring Data JPA가 이름에서 조회 조건을 구성하고, Hibernate가 SQL로 변환해 DB 드라이버를 통해 실행합니다. 이메일은 SQL에 직접 이어 붙이는 대신 매개변수 자리 `?`에 값으로 전달됩니다.

```sql
select ...
from reviews
where email = ?
  and deleted_at is null;
```

현재 테이블 이름이 `reviews`인 이유는 [Member](../src/main/java/com/project/sign/member/Member.java)에 `@Table(name = "reviews")`가 있기 때문입니다. 쿼리 결과 한 행을 예로 들면 다음과 같습니다.

| 필드 | 예시 값 |
| --- | --- |
| `id` | `42` |
| `email` | `member@example.com` |
| `hash_password` | `{bcrypt}...` |
| `role` | `USER` |
| `deleted_at` | `NULL` |

조회 결과는 `Optional<Member>`로 돌아옵니다. `Optional`은 값이 있을 수도 없을 수도 있다는 것을 나타내는 상자입니다. 결과가 비어 있으면 `UsernameNotFoundException`을 던집니다. 이메일이 없거나 삭제일이 기록된 회원이면 이 결과가 나옵니다.

값이 있으면 `new MemberPrincipal(member.get())`가 [MemberPrincipal](../src/main/java/com/project/sign/security/MemberPrincipal.java)을 만듭니다. 이미 읽어 온 `Member` 객체에서 이메일과 해시, 회원 ID, 역할을 가져와 인증에 쓸 객체를 구성하는 메모리 작업입니다. 역할 `USER`는 여기서 Spring Security 권한 이름인 `ROLE_USER`로도 표현됩니다.

## 5. Spring Security가 비밀번호를 비교합니다

`DaoAuthenticationProvider`는 조회 서비스에서 돌려받은 `MemberPrincipal`을 사용해 내부에서 다음과 같은 비교를 합니다.

```java
passwordEncoder.matches(입력비밀번호, 저장된비밀번호해시)
```

**해시**는 비밀번호를 비교할 수 있도록 계산해 저장한 값입니다. 인코더는 저장된 `{bcrypt}` 접두사를 보고 BCrypt를 고릅니다. 저장값에 들어 있는 비교용 정보로 입력 비밀번호가 맞는지 계산합니다. 이 과정은 메모리에서 일어나며 같은 회원을 다시 SQL로 조회하지 않습니다.

- **맞으면** Spring Security가 인증된 결과 객체를 만들고 `principal`에 `MemberPrincipal`을 담습니다. `ProviderManager`는 기본 설정에 따라 결과에서 비밀번호 관련 참조를 지웁니다. 회원 ID와 역할은 남아 있으므로 토큰 발급에 사용할 수 있습니다. 이 정리는 DB의 비밀번호 해시를 변경하지 않습니다.
- **틀리면** `BadCredentialsException`이 발생하고 토큰 발급 단계로 넘어가지 않습니다. 회원 조회가 실패했을 때도 기본 설정으로 같은 예외가 전달됩니다. 회원이 없는 경우에도 Spring Security는 내부 비교용 해시를 사용해 비교 연산을 수행합니다. 응답과 비교 시간 차이로 이메일 등록 여부를 알아내기 어렵게 하기 위한 처리입니다.

`AuthService`의 `.getPrincipal()`은 인증 결과에서 사용자 객체를 꺼내는 메모리 접근입니다. `(MemberPrincipal)`은 꺼낸 객체를 현재 코드가 넣어 둔 구체 타입으로 다루겠다는 의미입니다.

## 6. 인증된 회원의 정보로 JWT 두 개를 발급합니다

[JwtTokenService](../src/main/java/com/project/sign/security/JwtTokenService.java)는 현재 시각을 읽고 토큰의 **클레임**, 즉 토큰 안의 항목을 만듭니다. 다음 표는 액세스 토큰에 들어가는 값입니다.

| 항목 | 예시 | 뜻 |
| --- | --- | --- |
| `sub` | `"42"` | 누구의 토큰인지 나타내는 회원 ID |
| `role` | `"USER"` | 발급 당시 회원 역할 |
| `iss` | `"sign"` | 이 토큰을 발급한 주체 |
| `aud` | `["sign-api"]` | 이 토큰을 사용할 대상 |
| `token_type` | `"access"` | 이 토큰의 사용 목적 |
| `iat`, `exp` | 발급 시각, 발급 시각 + 15분 | 언제 만들었고 언제 만료되는지 |

Nimbus 인코더가 헤더와 클레임을 JWT 형식으로 만들고, 시작할 때 준비한 비밀 키를 사용해 HS256 서명을 붙입니다. **서명**은 서버가 나중에 토큰 내용이 바뀌었는지 확인할 때 쓰는 값입니다. 클레임에는 이메일이나 비밀번호가 들어가지 않습니다. 토큰 발급은 DB에 행을 추가하지 않습니다.

리프레시 토큰은 `token_type`이 `"refresh"`이고, 대상은 `sign-auth`이며, 발급 시점부터 7일 동안 유효합니다. 역할은 담지 않습니다. 개발 환경은 [application-dev.yaml](../src/main/resources/application-dev.yaml)의 임시 키를 사용할 수 있습니다. 운영 환경에는 서로 다른 32바이트 이상 키를 Base64로 인코딩해 `JWT_ACCESS_SECRET_BASE64`와 `JWT_REFRESH_SECRET_BASE64`로 각각 주입합니다.

## 7. 컨트롤러가 HTTP 응답을 반환합니다

`AuthService`는 액세스 토큰과 두 토큰의 유효 기간을 `LoginResponse`에 담고 리프레시 토큰은 별도로 컨트롤러에 전달합니다. 컨트롤러가 `Set-Cookie` 헤더를 만들면 브라우저가 리프레시 토큰을 저장하고, Spring MVC가 `LoginResponse`를 JSON으로 보냅니다. `HttpOnly`는 브라우저 JavaScript에서 쿠키 값을 읽지 못하게 하는 설정입니다.

```http
HTTP/1.1 200 OK
Cache-Control: no-store
Content-Type: application/json
Set-Cookie: refreshToken=<리프레시 JWT>; Path=/api/v1/auth/refresh; Max-Age=604800; Secure; HttpOnly; SameSite=None

{"accessToken":"<액세스 JWT>","tokenType":"Bearer","expiresIn":900,"refreshExpiresIn":604800}
```

| 실패한 위치 | 클라이언트 결과 |
| --- | --- |
| 잘못되거나 누락된 JSON 본문 | `400 Bad Request`와 `INVALID_REQUEST_BODY` |
| 빈 값, 이메일 형식 오류, 비밀번호 72바이트 초과 | `400 Bad Request`와 `VALIDATION_FAILED`, 실패한 필드 목록 |
| 미등록·삭제 회원 또는 비밀번호 불일치 | 공통 `401 Unauthorized`와 `INVALID_CREDENTIALS` |

## 로그인 다음 요청에서는 무엇을 확인하나요?

클라이언트는 보호된 API를 요청할 때 `Authorization: Bearer <accessToken>`을 보냅니다. 이제 Spring Security는 `JwtDecoder`로 서명과 만료, 발급자, 사용 대상, 회원 ID 형식, 역할을 검증합니다. 역할을 `ROLE_USER`나 `ROLE_ADMIN`으로 바꿔 접근 규칙도 확인합니다. 이 JWT 인증 경로에서는 `MemberDetailsService`를 다시 호출하지 않습니다. 예를 들어 로그인 후 DB에서 역할이 바뀌어도 이미 발급된 토큰에는 발급 당시 역할이 들어 있습니다.

액세스 토큰을 갱신하려면 `POST /api/v1/auth/refresh`를 `Content-Type: application/json`으로 보내면 됩니다. 요청 본문은 필요 없고 브라우저가 쿠키를 전송합니다. 서버는 쿠키를 검증하고 DB에서 삭제되지 않은 회원과 현재 역할을 조회해 새 15분 액세스 토큰을 반환합니다. 리프레시 쿠키가 없거나 유효하지 않으면 `401`이 반환됩니다. 처음 받은 리프레시 토큰은 원래 만료 시각까지 사용할 수 있습니다.

```javascript
const refreshAccessToken = (apiOrigin) =>
  fetch(`${apiOrigin}/api/v1/auth/refresh`, {
    method: "POST",
    credentials: "include",
    headers: { "Content-Type": "application/json" },
  });
```

프런트엔드와 API의 출처가 다르면 로그인 요청에도 `credentials: "include"`를 지정하고 서버의 `FRONTEND_ORIGIN`에 해당 프런트엔드 출처를 설정합니다. 개발 프로필은 로컬 HTTP를 위해 `SameSite=Lax`를 사용하고 운영은 HTTPS에서 `Secure; SameSite=None`을 사용합니다. 서로 다른 사이트 사이의 쿠키 전송은 브라우저의 서드파티 쿠키 설정에도 영향을 받습니다.

로그인할 계정이 없다면 `POST /api/v1/auth/register`에 `email`, `password`, `nickname`을 보내 가입합니다. 서버가 비밀번호를 해시해 저장하고 `201 Created`와 `memberId`를 반환합니다. 이메일 또는 닉네임이 중복되면 `409 Conflict`입니다.

## 직접 확인해 보기

[JwtSecurityTests](../src/test/java/com/project/sign/JwtSecurityTests.java)의 `memberReceivesAnAccessTokenAndCanUseItWithoutASession()`은 회원을 H2에 저장한 뒤 MVC 요청으로 로그인하고, 반환된 JWT로 보호 경로에 접근합니다. `invalidCredentialsAndDeletedMembersReceiveTheSameResponse()`에서는 틀린 비밀번호, 미등록 회원, 삭제 회원을 각각 확인합니다.

```powershell
.\gradlew.bat test --tests com.project.sign.JwtSecurityTests
```

코드를 따라가며 세 질문에 답해 보세요.

1. `AuthService`에 저장소 호출이 없어도 회원을 찾는 이유는 무엇인가요?
2. DB는 어느 줄에서 조회되고, 입력 비밀번호는 누가 비교하나요?
3. `expiresIn`이 `900`인 이유는 무엇인가요?

답은 각각 **인증 담당자가 미리 주입받은 조회 서비스를 호출하기 때문**, **`MemberDetailsService`의 저장소 호출에서 조회하고 `DaoAuthenticationProvider`가 비교**, **발급 시각과 만료 시각의 차이가 15분이기 때문**입니다.

프레임워크 내부 메서드 이름은 프로젝트가 사용하는 Spring Security 7.1.2의 소스를 기준으로 설명했습니다. 로그인에서 회원을 조회하는 호출 순서는 IntelliJ 디버거로 확인했고, H2 테스트 로그에서도 이메일과 삭제일 조건이 들어간 SELECT를 확인했습니다.
