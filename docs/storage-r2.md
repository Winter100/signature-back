# R2 직접 업로드 설정

1. 운영 PostgreSQL에 `database/storage-image-upload.sql`을 적용합니다.
2. Cloudflare Dashboard의 **R2 Object Storage**에서 전용 비공개 버킷을 만들고 해당 버킷의 **Object Read & Write** API 토큰을 발급합니다.
3. Spring 서버에 `STORAGE_R2_ACCOUNT_ID`, `STORAGE_R2_BUCKET`, `STORAGE_R2_ACCESS_KEY_ID`, `STORAGE_R2_SECRET_ACCESS_KEY`를 설정합니다. `STORAGE_R2_BUCKET`을 설정하면 업로드 API와 DB 정리 스케줄이 활성화됩니다.
4. 버킷 **Settings → CORS Policy**에서 실제 프론트 Origin을 등록합니다. 아래 Origin을 교체하고 개발과 운영 Origin은 각각 등록합니다.

```json
[
  {
    "AllowedOrigins": ["https://frontend.example"],
    "AllowedMethods": ["PUT"],
    "AllowedHeaders": ["Content-Type", "If-None-Match"]
  }
]
```

5. 버킷 **Settings → Object Lifecycle Rules**에서 접두사 `staging/`에 객체 생성 후 1일 만료 규칙을 추가합니다. 연결하지 않은 DB 기록은 발급 후 2일이 지나면 정리합니다. 사용 완료 기록은 이미 사용한 키의 재연결을 차단하기 위해 보존합니다.

## 브라우저 요청

- 인증된 `POST /api/v1/storage/uploads`에 `{ "purpose": "PROFILE", "contentType": "image/png", "contentLength": 1234 }` 형식으로 파일의 실제 타입과 크기를 보냅니다. 응답의 `expiresAt`은 PUT URL이 만료되는 시각입니다.
- `fetch(uploadUrl, { method: "PUT", headers, body: file, credentials: "omit" })`로 파일을 전송합니다. 파일 본문은 `File` 또는 `Blob`을 사용합니다. 브라우저가 `Content-Length`를 계산합니다. 서명 URL을 로그에 남기지 않습니다.
- PUT 성공 후 인증된 `POST /api/v1/storage/uploads/{key}/complete`를 호출합니다. 검증 및 연결 기한은 발급 후 30분입니다.
- 완료 API는 R2의 `HeadObject`로 객체 존재 여부, `Content-Type`, 바이트 크기를 확인합니다. 이미지 본문, 실제 인코딩, 해상도는 검사하지 않습니다.

## 회원 이미지 연결

- 기존 업로드 테이블이 있는 DB에 `database/member-r2-images.sql`을 적용한 뒤 백엔드를 배포합니다. 기존 이미지 컬럼과 테이블은 보존되며 새 키가 없는 회원은 기본 이미지로 표시됩니다.
- 프로필 이미지는 `PROFILE`로 업로드한 뒤 `PUT /api/v1/member/profile`에 `{"nickname":"닉네임","profileImageKey":"<UUID>"}`를 보냅니다. 키를 생략하거나 `null`로 보내면 현재 이미지가 유지됩니다.
- 회원과 크리에이터는 모두 프로필 이미지를 사용합니다. `.env`에 `STORAGE_R2_PUBLIC_BASE_URL=https://images.example.com`을 설정하면 응답의 `profileImage`는 `https://images.example.com/members/profile/<UUID>`가 됩니다. 운영에서는 같은 이름의 환경 변수를 설정합니다. 값이 비어 있으면 기존 Spring 이미지 경로를 사용합니다.
- 공개 주소는 `members/profile/` 객체를 제공하는 HTTPS 주소를 사용합니다. 같은 버킷에는 `staging/` 객체가 있으므로 버킷 전체를 공개하기 전에 접근 범위를 확인합니다. `members/profile/`에는 버킷 만료 규칙을 적용하지 않습니다.

## 교체된 회원 이미지 삭제

- 서버 배포 전에 운영 PostgreSQL에 `database/storage-image-delete.sql`을 적용합니다.
- 프로필 이미지를 교체하면 이전 객체 키를 `storage_image_delete`에 기록합니다. 한국 시간 기준으로 교체 후 24시간이 지난 시점 이상의 첫 자정에 삭제합니다.
- R2 삭제에 실패하면 실패 횟수를 누적하고 다음 자정에 재시도합니다. 서버가 자정에 실행되지 않았다면 다음 자정에 밀린 건을 처리합니다. 삭제 성공 시 완료 시각과 누적 실패 횟수를 보존합니다.
- 미참조 영구 객체 정리 스케줄을 활성화한 경우 생성 후 2일이 지난 프로필 이미지 중 삭제 예약 기록이 없는 객체를 검사합니다.

## 기존 포토카드 제거 마이그레이션

1. 기존 백엔드를 중지합니다. `member-r2-images.sql`과 `storage-image-delete.sql`이 적용된 DB를 대상으로 작업합니다.
2. R2 S3 API의 `ListObjectsV2`로 사용하는 버킷의 `members/photo-card/` 객체 키를 모두 조회합니다. AWS CLI를 사용하는 경우 `aws s3api list-objects-v2 --endpoint-url <R2_ENDPOINT> --bucket <BUCKET> --prefix members/photo-card/ --query 'Contents[].Key' --output json`으로 목록을 얻을 수 있습니다. 목록을 `object_key` 헤더가 있는 한 열짜리 CSV로 저장합니다.
3. 같은 `psql` 세션에서 아래 순서로 목록을 불러오고 제거 마이그레이션을 실행합니다. 목록이 비어 있으면 SQL 파일만 실행하면 됩니다.

   ```sql
   CREATE TEMP TABLE retired_photo_card_objects (object_key text PRIMARY KEY);
   \copy retired_photo_card_objects FROM 'photo-card-keys.csv' WITH (FORMAT csv, HEADER true)
   \i database/remove-creator-photo-cards.sql
   ```

4. 새 백엔드를 시작합니다. 마이그레이션은 DB에 기록된 키와 목록의 키를 기존 삭제 큐에 넣은 뒤 포토카드 컬럼과 업로드 기록을 제거합니다. `staging/` 객체는 기존 버킷 만료 규칙으로 정리됩니다.

## 사인 선물 이미지

- 배포 전에 `database/signature-r2-images.sql`을 적용합니다. 기존 Base64 이미지는 보존됩니다. 운영에서 테이블을 재생성하지 않도록 실제 Hibernate `ddl-auto` 적용값을 배포 전에 확인합니다.
- 사인 선물은 `SIGNATURE` 및 `image/png`로 업로드를 발급하고, 브라우저에서 PUT 및 완료 확인을 실행합니다. 선물 요청 `POST /api/v1/sign/request/{requestId}/gift`에는 `imageKey`와 `message`를 보냅니다.
- Cloudflare R2에서 사인 전용 비공개 버킷을 만들고 공개 개발 URL과 공개 커스텀 도메인을 비활성화합니다. 환경 변수 `STORAGE_R2_SIGNATURE_BUCKET`, `STORAGE_R2_SIGNATURE_ACCESS_KEY_ID`, `STORAGE_R2_SIGNATURE_SECRET_ACCESS_KEY`를 설정합니다. 버킷은 프로필 버킷과 달라야 하며 토큰은 사인 버킷의 Object Read & Write 권한을 사용합니다. 비공개 버킷을 설정하지 않으면 사인 업로드는 HTTP 503을 반환합니다.
- 사인 버킷의 **Settings → CORS Policy**에 위와 같이 프런트 Origin, PUT, Content-Type, If-None-Match를 등록합니다. **Settings → Object Lifecycle Rules**에서 `staging/`에 생성 후 1일 만료 규칙을 추가하고, `signatures/`에는 자동 만료를 적용하지 않습니다.
- `GET /api/v1/sign/{id}/image`는 인증된 사인 소유자에게만 이미지를 제공합니다. 미참조 영구 이미지 정리 스케줄을 활성화한 경우 복사 후 DB 저장에 실패한 영구 이미지 중 생성 후 2일이 지나고 DB 참조가 없는 객체를 정리합니다.

## 미참조 이미지 정리 스케줄

미참조 영구 이미지의 버킷 전체 스캔은 기본적으로 비활성화합니다. 개발과 운영 DB가 동일한 버킷을 사용하는 경우 한 DB에서 참조하지 않는 다른 환경의 이미지가 삭제될 수 있습니다. 두 버킷이 해당 DB 전용으로 분리되어 있을 때만 `storage.r2.unreferenced-cleanup-cron` 설정(환경변수 `STORAGE_R2_UNREFERENCED_CLEANUP_CRON`)에 예를 들어 `0 0 3 * * *`를 지정하여 한국 시간 매일 03시에 실행할 수 있습니다. 이미지 교체에 따른 명시적 삭제 예약과 업로드 기록 정리는 기존 방식대로 동작합니다.
