# Signletter OCI VM 생성 재시도

Windows에서 오사카 홈 리전의 루트 구획에 Signletter A1 VM 한 대를 요청합니다. 기존 콘솔에서 선택한 공용 서브넷과 Ubuntu 24.04 ARM64 이미지의 OCID를 사용합니다. OCI API 키는 계정에 등록하고 로컬 `~/.oci/config`의 프로필에 연결합니다. VM 접속용 SSH 공개키는 별도 파일입니다.

1. Python 3.12 환경에 `oci==2.194.0`을 설치합니다.
2. `settings.example.json`을 `%LOCALAPPDATA%\Signletter-OCI\settings.json`으로 복사하고 실제 서브넷·이미지 OCID와 공개키 경로를 채웁니다. 개인 키는 이 JSON이나 Git에 넣지 않습니다.
3. 설정 확인과 작업 시작은 Windows PowerShell에서 실행합니다.

```powershell
$settings = "$env:LOCALAPPDATA\Signletter-OCI\settings.json"
python .\launch.py $settings --check
.\schedule.ps1 -PythonPath (Get-Command python).Source -SettingsPath $settings
```

`--check`는 OCI 읽기 요청만 실행합니다. 작업 이름은 `Signletter OCI A1 launch`입니다. 작업이 실행 중이고 OCI가 A1 용량 부족을 반환하면 응답으로부터 90초 후 재시도합니다. 생성 응답을 받으면 저장한 OCID의 상태만 조회합니다. `RUNNING`이면 공인 IPv4 조회를 시도하고 작업을 비활성화합니다. 복구에 수동 확인이 필요한 경우에도 작업을 비활성화합니다. PC에서 로그아웃하거나 전원이 꺼진 동안에는 실행되지 않으며, 다음 로그인 때 활성 작업이 이어집니다.

로그와 재시도 상태는 `%LOCALAPPDATA%\Signletter-OCI`에 저장합니다. 응답이 불명확한 상태에서 중복 생성을 방지하려면 `state.json`을 보관하고 OCI 콘솔에서 인스턴스 상태를 확인합니다.
