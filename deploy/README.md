# Signletter OCI 배포

OCI Ubuntu ARM64 VM에 Docker Engine과 Compose 플러그인을 설치하고 도메인의 A 레코드를 VM 공인 IP에 연결합니다. OCI와 VM 방화벽에서 TCP 80, 443을 허용합니다. SSH 접근은 관리 IP로 제한합니다.

## 최초 배포

1. 프론트와 백엔드의 `linux/arm64` 이미지를 각각 GHCR에 게시합니다. 서버에는 백엔드의 운영 배포 설정이 있는 `deploy/` 디렉터리를 복사합니다. 이미지가 비공개이면 서버에서 패키지 읽기 권한으로 `docker login ghcr.io`를 실행합니다.
2. 서버의 `deploy/`에서 `cp .env.example .env`와 `chmod 600 .env`를 실행합니다. `DOMAIN`에는 스킴을 제외한 도메인을 입력합니다. `FRONTEND_IMAGE`와 `BACKEND_IMAGE`에는 실제로 게시한 이미지 주소와 태그를 입력합니다. 배포 버전을 추적하려면 커밋 SHA 태그를 사용합니다.
3. `openssl rand -hex 32`로 DB 비밀번호를 만들고, `openssl rand -base64 32`를 각각 실행해 서로 다른 JWT 키 두 개를 만듭니다. R2 공개 이미지용 버킷, 비공개 서명용 버킷, 각각의 접근 키를 입력합니다. `STORAGE_R2_PUBLIC_BASE_URL`에는 공개 이미지 제공용 HTTPS 주소를 설정합니다. 브라우저가 직접 업로드하는 R2 버킷의 CORS에 서비스의 HTTPS 출처를 추가합니다. 기존 운영 DB와 분리해 시작할 때는 R2 버킷도 운영 전용으로 준비해 기존 객체가 섞이는 것을 방지할 수 있습니다.
4. 같은 디렉터리에서 다음 명령을 실행합니다.

   ```bash
   docker compose config --quiet
   docker compose pull
   docker compose up -d
   docker compose ps
   docker compose logs --tail=100 backend caddy
   ```

PostgreSQL은 `signletter-prod_postgres-data` 볼륨에 빈 `signature` DB를 생성합니다. Spring의 운영 프로필이 Flyway로 V1을 적용한 뒤 Hibernate로 스키마를 검증합니다. 회원, 서명, 플랫폼 데이터가 없는 상태에서 시작합니다. 재시작과 컨테이너 재생성에는 같은 볼륨을 사용합니다. `docker compose down -v`는 운영 DB 볼륨을 삭제하므로 일상적인 배포에서는 사용하지 않습니다. Flyway 적용 이력은 다음 명령으로 확인할 수 있습니다.

```bash
docker compose exec postgres psql -U signature -d signature \
  -c 'SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;'
```

최초 관리자가 필요하면 해당 계정을 서비스에서 직접 가입한 뒤, DB에서 가입 이메일을 확인하여 그 계정의 역할을 `ADMIN`으로 설정하고 다시 로그인합니다. 플랫폼 목록은 관리자 화면에서 등록합니다.

## 업데이트

새 이미지가 GHCR에 게시되면 `.env`에서 해당 서비스의 이미지 태그를 변경합니다. 프론트를 업데이트할 때는 아래 명령을 실행합니다. 백엔드는 서비스 이름을 `backend`로 지정합니다.

```bash
docker compose pull frontend
docker compose up -d --no-deps frontend
```

스키마 변경은 다음 버전의 Flyway SQL로 추가합니다. 이미 적용된 V1 파일은 그대로 두고, 운영 DB 백업은 VM 밖에도 보관합니다.
