# PV(Project Void)

![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring_Security-6DB33F?logo=springsecurity&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-4169E1?logo=postgresql&logoColor=white)
![JWT](https://img.shields.io/badge/JWT-0.12-000000?logo=jsonwebtokens&logoColor=white)
![AWS](https://img.shields.io/badge/AWS-EC2_·_ECR_·_S3-FF9900?logo=amazonwebservices&logoColor=white)
![Discord](https://img.shields.io/badge/Discord-Webhook-5865F2?logo=discord&logoColor=white)
[![CI](https://img.shields.io/github/actions/workflow/status/VOID-GSM/PV-Server/ci.yml?branch=main&label=CI&logo=github)](https://github.com/VOID-GSM/PV-Server/actions/workflows/ci.yml)

동아리 VOID의 팀관리 서비스 **PV**의 백엔드 서버입니다!    
활동 모집부터 출석, 공지, 일정, 회고까지 동아리 운영에 필요한 기능을 제공합니다.

## 주요 기능

- **팀원 관리** — 초대 링크 가입, 기기별 로그인 유지, 재입장 코드, 면접 관리
- **활동 운영** — 스터디 · 프로젝트 모집, 반복 일정 자동 생성, 출석 체크, 주제 투표
- **소통 · 알림** — 대상별 공지와 읽음 현황, 앱 내 알림 + 디스코드 웹훅
- **일정 · 업무** — 통합 캘린더, 보드 마감 관리, 담당자 지정 및 리마인드
- **기록** — 게시글 · 댓글, 노션 가져오기, 회고 · 업무일지 · 주간 리포트

## 📁 프로젝트 구조

```
PV-Server
├── .github
│   ├── workflows
│   │   ├── ci.yml                 # PR · push 시 빌드/테스트
│   │   └── deploy.yml             # ECR 이미지 push → SSM으로 EC2 배포
│   └── PULL_REQUEST_TEMPLATE.md
├── docs
│   └── db                         # 운영 DB에 수동 적용한 SQL 마이그레이션
├── src
│   ├── main
│   │   ├── java/pv
│   │   │   ├── PvApplication.java
│   │   │   ├── domain
│   │   │   │   ├── auth           # 초대 링크 가입 · 토큰 재발급 · 재입장 코드
│   │   │   │   ├── member         # 팀원 · 기수 · 전공 · 역할
│   │   │   │   ├── activity       # 스터디/프로젝트 개설 · 모집 · 반복 일정 · 주제 투표
│   │   │   │   ├── attendance     # 출석 코드 체크인 · 불참 사유 · 자동 마감
│   │   │   │   ├── notice         # 대상별 공지 · 읽음 현황 · 재알림
│   │   │   │   ├── notification   # 앱 내 알림 · 디스코드 웹훅
│   │   │   │   ├── calendar       # 개인 · 보드 · 활동 일정
│   │   │   │   ├── board          # 보드 · 마감 관리 · 마감 알림
│   │   │   │   ├── assignment     # 과제 · 담당자 지정
│   │   │   │   ├── posts          # 게시글 · 태그
│   │   │   │   ├── comments       # 댓글
│   │   │   │   ├── imports        # 노션 zip 가져오기
│   │   │   │   ├── files          # S3 Presigned URL 발급 · 파일 정리
│   │   │   │   ├── interviews     # 면접 그룹 · 질문
│   │   │   │   ├── retrospectives # 활동 회고
│   │   │   │   ├── worklogs       # 업무일지
│   │   │   │   ├── reports        # 주간 리포트
│   │   │   │   ├── skills         # 기술 스택 태그
│   │   │   │   └── home           # 홈 화면 집계
│   │   │   └── global
│   │   │       ├── config         # Security · S3 · Swagger · Async · Scheduling · Time
│   │   │       ├── security       # JWT 인증 필터 · Origin 검증 필터
│   │   │       ├── exception      # 커스텀 예외 · 전역 예외 처리
│   │   │       ├── entity         # 공통 엔티티
│   │   │       ├── init           # local 프로필 초기 데이터 생성
│   │   │       └── dev            # local 프로필 테스트 계정 · 토큰 발급
│   │   └── resources
│   │       └── application.properties
│   └── test
├── Dockerfile                     # multi-stage 빌드 · non-root 실행
├── docker-compose.yml             # backend + PostgreSQL
├── .env.example
└── build.gradle
```
