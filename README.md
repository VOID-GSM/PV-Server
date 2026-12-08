## Project_Void

> 동아리 VOID의 팀관리 서비스 **PV**의 백엔드 서버입니다.

활동 모집부터 출석, 공지, 일정, 회고까지 동아리 운영에 필요한 기능을 제공합니다.

<br>

## 주요 기능

| 기능 | 설명 |
| --- | --- |
| 👥 팀원 · 인증 | 초대 링크로 가입, 비밀번호 없이 기기별 로그인 유지, 재입장 코드 |
| 📚 활동 | 스터디·프로젝트 개설, 선착순/승인제 모집, 반복 일정(매일·매주·격주·매월) 자동 생성 |
| ✅ 출석 | 회차별 출석 코드 체크인, 불참 사유 제출 |
| 🗳️ 주제 투표 | 활동 회차별 주제 후보 등록과 투표 |
| 📢 공지 | 전체 / 기수·전공 / 활동 / 보드 대상 공지, 읽음 현황, 재알림 |
| 🔔 알림 | 앱 내 알림 + 디스코드 웹훅 (역할·사용자 멘션) |
| 📅 캘린더 | 개인·보드·활동 일정 관리 |
| 📋 보드 · 과제 | 마감 관리, 담당자 지정, 과제 리마인드 |
| 📝 게시글 · 댓글 | 활동 기록, 태그, 노션 가져오기 |
| 🎤 면접 | 지원자 면접 그룹 관리 |
| 🔁 회고 · 업무일지 · 리포트 | 활동 회고와 기록 정리 |

<br>

## 기술 스택

| 분류 | 기술 |
| --- | --- |
| Language | Java 21 |
| Framework | Spring Boot 4, Spring Security, Spring Data JPA |
| Database | PostgreSQL |
| Auth | JWT (Access 1시간 + 기기별 Refresh 토큰) |
| Storage | AWS S3 (Presigned URL) |
| Docs | Springdoc OpenAPI (Swagger UI) |
| Infra | Docker Compose, AWS EC2, GitHub Actions (CI/CD) |
| Notification | Discord Webhook |

<br>

## 브랜치 전략

| 브랜치 | 용도 |
| --- | --- |
| `main` | 운영 배포 |
| `develop` | 개발 통합 |
| `feat/*` | 기능 개발 |
| `fix/*` | 버그 수정 |
