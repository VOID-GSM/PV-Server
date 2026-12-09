package pv.domain.activity.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import pv.domain.notification.event.DiscordNoticeEvent;
import pv.domain.notification.message.DiscordEmbed;
import pv.domain.notification.message.DiscordMessageFormatter;
import pv.domain.notification.message.FrontLinks;
import pv.domain.notification.service.DiscordSettingService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pv.domain.activity.dto.request.*;
import pv.domain.activity.dto.response.*;
import pv.domain.activity.entity.*;
import pv.domain.activity.repository.*;
import pv.domain.attendance.service.AttendanceService;
import pv.domain.member.entity.Generation;
import pv.domain.activity.dto.query.*;
import pv.domain.member.entity.Major;
import pv.domain.member.entity.Member;
import pv.domain.member.entity.MemberStatus;
import pv.domain.member.repository.GenerationRepository;
import pv.domain.member.repository.MemberRepository;
import pv.global.exception.CustomException;
import java.time.Clock;
import java.util.Optional;
import java.util.List;

import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ActivityService {

    private final Clock clock;

    // 반복 회차를 자동 생성하는 최대 기간 (회차 폭증 방지)
    private static final long MAX_PERIOD_DAYS = 366;

    // 한 활동에 생성할 수 있는 최대 회차 수 (매일 반복 등으로 회차·출석 행이 폭증하는 것 방지)
    private static final int MAX_SESSIONS = 100;

    // 기본 주제 투표 오픈 일수
    private static final int DEFAULT_TOPIC_OPEN_DAYS = 3;

    // 투표 마감 시간
    private static final int TOPIC_VOTE_DEADLINE_HOUR = 15;

    private final ActivityRepository activityRepository;
    private final ActivityMemberRepository activityMemberRepository;
    private final ActivityApplicationRepository applicationRepository;
    private final ActivitySessionRepository sessionRepository;
    private final TopicCandidateRepository candidateRepository;
    private final TopicVoteRepository voteRepository;
    private final MemberRepository memberRepository;
    private final GenerationRepository generationRepository;
    private final AttendanceService attendanceService; // [출석]
    private final ApplicationEventPublisher eventPublisher;
    private final DiscordSettingService discordSettingService;
    private final FrontLinks frontLinks;

    // ===== 활동 =====

    // 필터는 팀 활동 수가 적다는 가정으로 메모리에서 처리
    // 컬렉션은 @BatchSize로 IN 조회
    public List<ActivitySummaryResponse> getActivities(
            Long loginMemberId,
            ActivityType type,
            Major major,
            Long generationId,
            ActivityStatus status
    ) {
        Member member = getMember(loginMemberId);

        List<Activity> all = activityRepository.findAllByTeamIdOrderByIdDesc(member.getTeamId());
        if (all.isEmpty()) {
            return List.of();
        }

        Set<Long> myActivityIds = new HashSet<>(
                activityMemberRepository.findActivityIdsByMemberIdAndActivityIdIn(
                        member.getId(),
                        all.stream().map(Activity::getId).toList()));

        List<Activity> activities = all.stream()
                .filter(a -> member.isLeader()
                        || myActivityIds.contains(a.getId())
                        || isEligible(member, a))
                .filter(a -> type == null || a.getType() == type)
                .filter(a -> status == null || a.getStatus() == status)
                .filter(a -> major == null
                        || a.getTargetMajors().isEmpty()
                        || a.getTargetMajors().contains(major))
                .filter(a -> generationId == null
                        || a.getTargetGenerationIds().isEmpty()
                        || a.getTargetGenerationIds().contains(generationId))
                .toList();

        return toSummaries(activities, member.getId());
    }

    // 개설자는 자동으로 스터디장으로 등록
    // 활동 기간 안의 반복 회차를 한 번에 생성
    @Transactional
    public ActivitySummaryResponse createActivity(
            Long loginMemberId,
            ActivityCreateRequest request
    ) {
        Member member = getMember(loginMemberId);

        validatePeriod(request.startDate(), request.endDate());

        Set<Major> majors =
                request.targetMajors() == null
                        ? Set.of()
                        : request.targetMajors();

        Set<Long> generationIds =
                request.targetGenerationIds() == null
                        ? Set.of()
                        : request.targetGenerationIds();

        validateGenerations(member, generationIds);

        // 반복 규칙: 종류가 없으면 매주. 매주/격주는 선택한 요일들(없으면 기존 단일 요일, 그것도 없으면 수요일)
        RepeatType repeatType = request.repeatType() == null ? RepeatType.WEEKLY : request.repeatType();
        Set<DayOfWeek> repeatDays = resolveRepeatDays(repeatType, request);
        DayOfWeek day = repeatDays.isEmpty()
                ? request.startDate().getDayOfWeek()
                : repeatDays.stream().min(Comparator.naturalOrder()).orElseThrow();

        List<LocalDate> dates = RepeatSchedule.dates(
                request.startDate(),
                request.endDate(),
                repeatType,
                repeatDays
        );

        if (dates.size() > MAX_SESSIONS) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "회차는 최대 " + MAX_SESSIONS + "개까지 만들 수 있습니다. 기간이나 반복 규칙을 조정해주세요."
            );
        }

        if (dates.isEmpty()) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "활동 기간 안에 반복 요일이 없습니다."
            );
        }

        Activity activity = activityRepository.save(
                new Activity(
                        member.getTeamId(),
                        member.getId(),
                        request.type(),
                        request.name(),
                        request.description(),
                        majors,
                        generationIds,
                        request.capacity(),
                        request.startDate(),
                        request.endDate(),
                        repeatType,
                        repeatDays,
                        day,
                        request.repeatTime(),
                        request.recruitMode(),
                        request.topicMode(),
                        request.topicOpenDaysBefore() == null
                                ? DEFAULT_TOPIC_OPEN_DAYS
                                : request.topicOpenDaysBefore()
                )
        );

        activityMemberRepository.save(
                new ActivityMember(
                        activity.getId(),
                        member.getId(),
                        ActivityRole.LEADER
                )
        );

        List<ActivitySession> sessions = new ArrayList<>();

        for (int i = 0; i < dates.size(); i++) {
            sessions.add(
                    new ActivitySession(
                            activity.getId(),
                            i + 1,
                            dates.get(i),
                            request.repeatTime()
                    )
            );
        }

        // [출석] saveAll 반환값(ID 채워진 엔티티)을 사용
        List<ActivitySession> saved = sessionRepository.saveAll(sessions);

        // [출석] 개설 시점 참여자는 개설자 1명뿐이므로 멤버 조회 쿼리 없이 바로 전달
        List<Long> memberIds = List.of(member.getId());
        for (ActivitySession s : saved) {
            attendanceService.openSession(
                    s.getId(),
                    activity.getId(),
                    startAtOf(s),
                    memberIds
            );
        }

        // 디스코드 알림: '디스코드 웹훅'을 선택한 경우에만 보낸다. 선택한 대상 기수/전공 역할을 멘션한다.
        if (request.discordEnabled()) {
            List<String> roleIds = discordSettingService.findRoleIds(activity.getTeamId(), generationIds, majors);
            eventPublisher.publishEvent(
                    new DiscordNoticeEvent(
                            activity.getTeamId(),
                            DiscordMessageFormatter.roleMentions(roleIds),
                            false, Set.copyOf(roleIds), Set.of(),
                            activityCreatedEmbed(activity)
                    )
            );
        }

        return ActivitySummaryResponse.of(activity, 1, true);
    }

    public ActivityDetailResponse getActivity(
            Long loginMemberId,
            Long activityId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityOf(member, activityId);

        List<ActivityMember> members =
                activityMemberRepository.findAllByActivityIdOrderByJoinedAtAsc(
                        activityId
                );

        Map<Long, String> names = memberNames(
                members.stream()
                        .map(ActivityMember::getMemberId)
                        .collect(Collectors.toSet())
        );

        LocalDate today = LocalDate.now(clock);
        LocalDateTime now = LocalDateTime.now(clock);

        List<SessionResponse> upcoming =
                sessionRepository
                        .findTop3ByActivityIdAndStatusAndSessionDateGreaterThanEqualOrderBySessionDateAsc(
                                activityId,
                                SessionStatus.SCHEDULED,
                                today
                        )
                        .stream()
                        .map(s -> SessionResponse.of(
                                s,
                                isVotingOpen(activity, s, now)
                        ))
                        .toList();

        List<ActivityDetailResponse.GenerationItem> generations =
                generationRepository.findAllById(activity.getTargetGenerationIds())
                        .stream()
                        .sorted(Comparator.comparing(Generation::getNumber))
                        .map(g -> new ActivityDetailResponse.GenerationItem(
                                g.getId(),
                                g.getNumber()
                        ))
                        .toList();

        String myApplicationStatus = applicationRepository
                .findByActivityIdAndMemberId(activityId, member.getId())
                .map(a -> a.getStatus().name())
                .orElse("NONE");
        return ActivityDetailResponse.of(
                activity,
                ActivitySummaryResponse.of(
                        activity,
                        members.size(),
                        members.stream().anyMatch(m -> m.getMemberId().equals(member.getId()))),
                generations,
                members.stream()
                        .map(m -> ActivityMemberResponse.of(m, names.get(m.getMemberId())))
                        .toList(),
                upcoming,
                myApplicationStatus
        );
    }

    @Transactional
    public void updateActivity(
            Long loginMemberId,
            Long activityId,
            ActivityUpdateRequest request
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityForUpdate(member, activityId);

        requireManager(member, activityId);

        if (request.startDate() != null || request.endDate() != null) {
            throw error(HttpStatus.BAD_REQUEST, "활동 기간은 수정할 수 없습니다.");
        }

        if (request.targetGenerationIds() != null) {
            validateGenerations(member, request.targetGenerationIds());
        }

        if (request.capacity() != null
                && request.capacity()
                < activityMemberRepository.countByActivityId(activityId)) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "현재 참여자 수보다 모집 인원을 줄일 수 없습니다."
            );
        }

        // 기간은 회차가 이미 생성돼 있어 수정할 수 없다.
        activity.update(
                request.name(),
                request.description(),
                request.targetMajors(),
                request.targetGenerationIds(),
                request.capacity()
        );

        if (request.status() != null) {
            activity.changeStatus(request.status());
        }
    }

    // 자식 데이터를 벌크 쿼리로 먼저 지운 뒤 활동 삭제
    @Transactional
    public void deleteActivity(
            Long loginMemberId,
            Long activityId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityForUpdate(member, activityId);

        requireManager(member, activityId);

        // [출석] 출석/불참/출석회차를 가장 먼저 삭제
        attendanceService.deleteAllByActivity(activityId);

        voteRepository.deleteAllByActivityId(activityId);
        candidateRepository.deleteAllByActivityId(activityId);
        sessionRepository.deleteAllByActivityId(activityId);
        applicationRepository.deleteAllByActivityId(activityId);
        activityMemberRepository.deleteAllByActivityId(activityId);

        activityRepository.delete(activity);
    }

    // ===== 참여 신청 =====

    // 활동 행을 잠가 정원 초과 및 중복 신청 방지
    @Transactional
    public ApplicationResponse apply(
            Long loginMemberId,
            Long activityId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityForUpdate(member, activityId);

        if (activity.getStatus() != ActivityStatus.RECRUITING) {
            throw error(
                    HttpStatus.CONFLICT,
                    "모집 중인 활동이 아닙니다."
            );
        }

        validateEligible(member, activity);

        if (activityMemberRepository.existsByActivityIdAndMemberId(activityId, member.getId())) {
            throw error(HttpStatus.CONFLICT, "이미 신청했거나 참여 중인 활동입니다.");
        }

        Optional<ActivityApplication> previous =
                applicationRepository.findByActivityIdAndMemberId(activityId, member.getId());

        if (previous.isPresent()) {
            if (previous.get().getStatus() != ApplicationStatus.REJECTED) {
                throw error(HttpStatus.CONFLICT, "이미 신청했거나 참여 중인 활동입니다.");
            }
            // 거절된 이전 신청서는 지우고 새로 신청
            applicationRepository.delete(previous.get());
            applicationRepository.flush();
        }

        ActivityApplication application;

        if (activity.getRecruitMode() == RecruitMode.FIRST_COME) {
            ensureCapacity(activity);

            application = applicationRepository.save(
                    new ActivityApplication(
                            activityId,
                            member.getId(),
                            ApplicationStatus.APPROVED
                    )
            );

            activityMemberRepository.save(
                    new ActivityMember(
                            activityId,
                            member.getId(),
                            ActivityRole.MEMBER
                    )
            );

            // [출석] 선착순은 즉시 참여 확정
            attendanceService.addMember(activityId, member.getId());
        } else {
            // 승인제는 대기 상태이므로 출석 생성 X
            application = applicationRepository.save(
                    new ActivityApplication(
                            activityId,
                            member.getId(),
                            ApplicationStatus.PENDING
                    )
            );
        }

        return ApplicationResponse.of(application, member.getName());
    }

    // 전공과 기수를 모두 만족해야 대상자. 비어 있는 조건은 전체 허용.
    private boolean isEligible(Member member, Activity activity) {
        Set<Major> majors = activity.getTargetMajors();
        boolean majorOk = majors.isEmpty()
                || !Collections.disjoint(majors, member.getMajors());

        Set<Long> generationIds = activity.getTargetGenerationIds();
        boolean generationOk = generationIds.isEmpty()
                || (member.getGeneration() != null
                && generationIds.contains(member.getGeneration().getId()));

        return majorOk && generationOk;
    }

    public List<ApplicationResponse> getApplications(
            Long loginMemberId,
            Long activityId
    ) {
        Member member = getMember(loginMemberId);

        getActivityOf(member, activityId);
        requireManager(member, activityId);

        List<ActivityApplication> applications =
                applicationRepository.findAllByActivityIdOrderByCreatedAtAsc(
                        activityId
                );

        Map<Long, String> names = memberNames(
                applications.stream()
                        .map(ActivityApplication::getMemberId)
                        .collect(Collectors.toSet())
        );

        return applications.stream()
                .map(a -> ApplicationResponse.of(
                        a,
                        names.get(a.getMemberId())
                ))
                .toList();
    }

    // 참여 신청 취소 또는 활동 나가기
    @Transactional
    public void cancelMyApplication(
            Long loginMemberId,
            Long activityId
    ) {
        Member member = getMember(loginMemberId);

        getActivityForUpdate(member, activityId);

        // 활동 멤버 조회
        Optional<ActivityMember> activityMember =
                activityMemberRepository.findByActivityIdAndMemberId(
                        activityId,
                        member.getId()
                );

        // 참여 신청서 조회 (없을 수도 있음)
        Optional<ActivityApplication> application =
                applicationRepository.findByActivityIdAndMemberId(
                        activityId,
                        member.getId()
                );

        // 멤버도 신청서도 없다면 취소할 대상이 없음
        if (activityMember.isEmpty() && application.isEmpty()) {
            throw error(
                    HttpStatus.NOT_FOUND,
                    "존재하지 않는 참여 신청입니다."
            );
        }

        // 활동 멤버라면 활동에서 나가기
        activityMember.ifPresent(am -> {
            // 스터디장은 역할을 변경한 뒤에만 나갈 수 있음
            if (am.getRole() == ActivityRole.LEADER) {
                throw error(
                        HttpStatus.CONFLICT,
                        "스터디장은 역할을 변경한 뒤 취소할 수 있습니다."
                );
            }

            // 활동 멤버 삭제
            activityMemberRepository.delete(am);

            // 해당 활동에서 내가 진행한 투표 삭제
            voteRepository.deleteAllByActivityIdAndMemberId(
                    activityId,
                    member.getId()
            );

            // [출석] 활동 멤버였던 경우에만 (대기 중 신청 취소는 해당 없음)
            attendanceService.removeMember(activityId, member.getId());
        });

        // 신청서가 존재하는 경우에만 삭제
        application.ifPresent(applicationRepository::delete);
    }

    @Transactional
    public void approveApplication(
            Long loginMemberId,
            Long activityId,
            Long applicationId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityForUpdate(member, activityId);

        requireManager(member, activityId);


        ActivityApplication application =
                findApplication(applicationId, activityId);

        if (application.getStatus() != ApplicationStatus.PENDING) {
            throw error(
                    HttpStatus.CONFLICT,
                    "승인 대기 상태가 아닙니다."
            );
        }

        ensureCapacity(activity);

        application.approve();

        activityMemberRepository.save(
                new ActivityMember(
                        activityId,
                        application.getMemberId(),
                        ActivityRole.MEMBER
                )
        );

        // [출석] 승인 = 참여 확정
        attendanceService.addMember(activityId, application.getMemberId());
    }

    @Transactional
    public void rejectApplication(
            Long loginMemberId,
            Long activityId,
            Long applicationId
    ) {
        Member member = getMember(loginMemberId);

        getActivityForUpdate(member, activityId);
        requireManager(member, activityId);

        ActivityApplication application =
                findApplication(applicationId, activityId);

        if (application.getStatus() != ApplicationStatus.PENDING) {
            throw error(
                    HttpStatus.CONFLICT,
                    "승인 대기 상태가 아닙니다."
            );
        }

        application.reject();
    }

    // ===== 참여자 =====

    public List<ActivityMemberResponse> getMembers(
            Long loginMemberId,
            Long activityId
    ) {
        Member member = getMember(loginMemberId);

        getActivityOf(member, activityId);

        List<ActivityMember> members =
                activityMemberRepository.findAllByActivityIdOrderByJoinedAtAsc(
                        activityId
                );

        Map<Long, String> names = memberNames(
                members.stream()
                        .map(ActivityMember::getMemberId)
                        .collect(Collectors.toSet())
        );

        return members.stream()
                .map(m -> ActivityMemberResponse.of(
                        m,
                        names.get(m.getMemberId())
                ))
                .toList();
    }

    @Transactional
    public void changeMemberRole(
            Long loginMemberId,
            Long activityId,
            Long targetMemberId,
            MemberRoleUpdateRequest request
    ) {
        Member member = getMember(loginMemberId);

        getActivityForUpdate(member, activityId);
        requireManager(member, activityId);

        ActivityMember target =
                activityMemberRepository
                        .findByActivityIdAndMemberId(
                                activityId,
                                targetMemberId
                        )
                        .orElseThrow(() -> error(
                                HttpStatus.NOT_FOUND,
                                "활동 참여자가 아닙니다."
                        ));

        if (target.getRole() == ActivityRole.LEADER
                && request.role() != ActivityRole.LEADER
                && activityMemberRepository.countByActivityIdAndRole(
                activityId, ActivityRole.LEADER) <= 1) {
            throw error(
                    HttpStatus.CONFLICT,
                    "마지막 스터디장은 역할을 변경할 수 없습니다. 다른 참여자를 스터디장으로 먼저 지정해주세요."
            );
        }

        target.changeRole(request.role());
    }

    // ===== 회차 =====

    public List<SessionResponse> getSessions(
            Long loginMemberId,
            Long activityId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityOf(member, activityId);

        LocalDateTime now = LocalDateTime.now(clock);

        return sessionRepository
                .findAllByActivityIdOrderBySessionNoAsc(activityId)
                .stream()
                .map(s -> SessionResponse.of(
                        s,
                        isVotingOpen(activity, s, now)
                ))
                .toList();
    }

    public SessionResponse getSession(
            Long loginMemberId,
            Long activityId,
            Long sessionId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityOf(member, activityId);

        ActivitySession session = findSession(
                activityId,
                sessionId
        );

        return SessionResponse.of(
                session,
                isVotingOpen(
                        activity,
                        session,
                        LocalDateTime.now(clock)
                )
        );
    }

    // 회차 행을 잠그고 수정한다.
    // 지정형의 기존 주제 입력 및 회차 수정 기능을 유지한다.
    @Transactional
    public void updateSession(
            Long loginMemberId,
            Long activityId,
            Long sessionId,
            SessionUpdateRequest request
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityOf(member, activityId);

        requireManager(member, activityId);

        ActivitySession session =
                getSessionForUpdate(activityId, sessionId);

        LocalDate date = request.sessionDate();

        if (date != null
                && (date.isBefore(activity.getStartDate())
                || date.isAfter(activity.getEndDate()))) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "회차 날짜는 활동 기간 안이어야 합니다."
            );
        }

        session.update(
                request.topic(),
                date,
                request.sessionTime(),
                request.status()
        );
    }

    // ===== 주제 후보 / 투표 =====

    public List<TopicCandidateResponse> getCandidates(
            Long loginMemberId,
            Long activityId,
            Long sessionId
    ) {
        Member member = getMember(loginMemberId);

        getActivityOf(member, activityId);
        findSession(activityId, sessionId);

        List<TopicCandidate> candidates =
                candidateRepository.findAllBySessionIdOrderByIdAsc(
                        sessionId
                );

        Map<Long, Long> counts = new HashMap<>();

        voteRepository.countBySessionIds(List.of(sessionId))
                .forEach(c -> counts.put(
                        c.candidateId(),
                        c.count()
                ));

        Long myCandidateId =
                voteRepository
                        .findBySessionIdAndMemberId(
                                sessionId,
                                member.getId()
                        )
                        .map(TopicVote::getCandidateId)
                        .orElse(null);

        Map<Long, String> names = memberNames(
                candidates.stream()
                        .map(TopicCandidate::getProposerId)
                        .collect(Collectors.toSet())
        );

        return candidates.stream()
                .map(c -> new TopicCandidateResponse(
                        c.getId(),
                        c.getTitle(),
                        c.getProposerId(),
                        names.get(c.getProposerId()),
                        counts.getOrDefault(c.getId(), 0L),
                        c.getId().equals(myCandidateId)
                ))
                .sorted(
                        Comparator.comparingLong(
                                        TopicCandidateResponse::voteCount
                                )
                                .reversed()
                                .thenComparing(
                                        TopicCandidateResponse::id
                                )
                )
                .toList();
    }

    @Transactional
    public TopicCandidateResponse proposeCandidate(
            Long loginMemberId,
            Long activityId,
            Long sessionId,
            TopicCandidateCreateRequest request
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityOf(member, activityId);

        requireParticipant(member, activityId);

        ActivitySession session =
                getSessionForUpdate(activityId, sessionId);

        requireVotingOpen(activity, session);

        String title = request.title().trim();

        if (candidateRepository.existsBySessionIdAndTitle(
                sessionId,
                title
        )) {
            throw error(
                    HttpStatus.CONFLICT,
                    "이미 제안된 주제입니다."
            );
        }

        TopicCandidate candidate = candidateRepository.save(
                new TopicCandidate(
                        sessionId,
                        member.getId(),
                        title
                )
        );

        return new TopicCandidateResponse(
                candidate.getId(),
                candidate.getTitle(),
                member.getId(),
                member.getName(),
                0,
                false
        );
    }

    // 회차당 1표
    // 회차 행 락과 (session_id, member_id) 유니크 제약으로 중복 투표 방지
    @Transactional
    public void vote(
            Long loginMemberId,
            Long activityId,
            Long sessionId,
            Long candidateId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityOf(member, activityId);

        requireParticipant(member, activityId);

        ActivitySession session =
                getSessionForUpdate(activityId, sessionId);

        requireVotingOpen(activity, session);

        candidateRepository
                .findByIdAndSessionId(candidateId, sessionId)
                .orElseThrow(() -> error(
                        HttpStatus.NOT_FOUND,
                        "존재하지 않는 주제 후보입니다."
                ));

        if (voteRepository.findBySessionIdAndMemberId(
                sessionId,
                member.getId()
        ).isPresent()) {
            throw error(
                    HttpStatus.CONFLICT,
                    "이미 투표했습니다. 취소 후 다시 투표해 주세요."
            );
        }

        voteRepository.save(
                new TopicVote(
                        sessionId,
                        candidateId,
                        member.getId()
                )
        );
    }

    @Transactional
    public void cancelVote(
            Long loginMemberId,
            Long activityId,
            Long sessionId,
            Long candidateId
    ) {
        Member member = getMember(loginMemberId);
        Activity activity = getActivityOf(member, activityId);

        requireParticipant(member, activityId);

        ActivitySession session =
                getSessionForUpdate(activityId, sessionId);

        requireVotingOpen(activity, session);

        TopicVote vote =
                voteRepository
                        .findBySessionIdAndMemberIdAndCandidateId(
                                sessionId,
                                member.getId(),
                                candidateId
                        )
                        .orElseThrow(() -> error(
                                HttpStatus.NOT_FOUND,
                                "존재하지 않는 투표입니다."
                        ));

        voteRepository.delete(vote);
    }

    // 스케줄러용:
    // 투표형 회차의 마감 시각이 지나면 최다 득표 주제를 확정한다.
    // 동률이면 먼저 제안된 후보를 선택한다.
    @Transactional
    public int confirmClosedTopics() {
        LocalDateTime now = LocalDateTime.now(clock);

        // 오늘 날짜까지의 미확정 투표형 회차를 조회한다.
        List<ActivitySession> sessions =
                sessionRepository.findClosedVoteSessions(
                        now.toLocalDate(),
                        SessionStatus.SCHEDULED,
                        TopicMode.VOTE
                );

        // 회차 당일 오후 3시가 지난 회차만 처리한다.
        sessions = sessions.stream()
                .filter(session -> !now.isBefore(
                        session.getSessionDate().atTime(
                                TOPIC_VOTE_DEADLINE_HOUR,
                                0
                        )
                ))
                .toList();

        if (sessions.isEmpty()) {
            return 0;
        }

        Set<Long> sessionIds = sessions.stream()
                .map(ActivitySession::getId)
                .collect(Collectors.toSet());

        Map<Long, List<VoteCount>> votesBySession =
                voteRepository.countBySessionIds(sessionIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                VoteCount::sessionId
                        ));

        Map<Long, TopicCandidate> candidates = new HashMap<>();

        candidateRepository.findAllBySessionIdIn(sessionIds)
                .forEach(candidate ->
                        candidates.put(
                                candidate.getId(),
                                candidate
                        )
                );

        int confirmed = 0;

        for (ActivitySession session : sessions) {
            List<VoteCount> votes =
                    votesBySession.get(session.getId());

            // 득표가 없는 회차는 자동 확정하지 않는다.
            if (votes == null || votes.isEmpty()) {
                continue;
            }

            // 득표수가 가장 많은 후보를 선택한다.
            // 동점이면 후보 ID가 더 작은 후보를 선택한다.
            VoteCount best = votes.stream()
                    .max(
                            Comparator.comparingLong(
                                            VoteCount::count
                                    )
                                    .thenComparing(
                                            VoteCount::candidateId,
                                            Comparator.reverseOrder()
                                    )
                    )
                    .orElse(null);

            TopicCandidate winner =
                    best == null
                            ? null
                            : candidates.get(best.candidateId());

            if (winner == null) {
                continue;
            }

            session.confirmTopic(winner.getTitle());
            confirmed++;
        }

        return confirmed;
    }

    // ===== 공통 =====

    // [출석] 회차 시작 일시 (시간이 없으면 해당 날짜 00:00)
    private LocalDateTime startAtOf(ActivitySession session) {
        LocalTime time = session.getSessionTime();
        return time == null
                ? session.getSessionDate().atStartOfDay()
                : session.getSessionDate().atTime(time);
    }

    // 가입 완료(JOINED)된 팀원만 사용 가능
    private Member getMember(Long loginMemberId) {
        Member member = memberRepository.findById(loginMemberId)
                .orElseThrow(() -> error(
                        HttpStatus.NOT_FOUND,
                        "존재하지 않는 멤버입니다."
                ));

        if (member.getStatus() != MemberStatus.JOINED) {
            throw error(
                    HttpStatus.FORBIDDEN,
                    "가입이 완료된 팀원만 사용할 수 있습니다."
            );
        }

        return member;
    }

    private Activity getActivityOf(Member member, Long activityId) {
        return activityRepository.findById(activityId)
                .filter(a -> a.getTeamId().equals(member.getTeamId()))
                .filter(a -> member.isLeader()
                        || isEligible(member, a)
                        || activityMemberRepository.existsByActivityIdAndMemberId(activityId, member.getId()))
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "존재하지 않는 활동입니다."));
    }

    // 변경 작업용: 활동 행을 잠그고 조회
    private Activity getActivityForUpdate(
            Member member,
            Long activityId
    ) {
        return activityRepository.findWithLockById(activityId)
                .filter(a -> a.getTeamId().equals(member.getTeamId()))
                .orElseThrow(() -> error(
                        HttpStatus.NOT_FOUND,
                        "존재하지 않는 활동입니다."
                ));
    }

    private ActivitySession findSession(
            Long activityId,
            Long sessionId
    ) {
        return sessionRepository
                .findByIdAndActivityId(sessionId, activityId)
                .orElseThrow(() -> error(
                        HttpStatus.NOT_FOUND,
                        "존재하지 않는 회차입니다."
                ));
    }

    private ActivitySession getSessionForUpdate(
            Long activityId,
            Long sessionId
    ) {
        return sessionRepository.findWithLockById(sessionId)
                .filter(s -> s.getActivityId().equals(activityId))
                .orElseThrow(() -> error(
                        HttpStatus.NOT_FOUND,
                        "존재하지 않는 회차입니다."
                ));
    }

    private ActivityApplication findApplication(
            Long applicationId,
            Long activityId
    ) {
        return applicationRepository
                .findByIdAndActivityId(applicationId, activityId)
                .orElseThrow(() -> error(
                        HttpStatus.NOT_FOUND,
                        "존재하지 않는 참여 신청입니다."
                ));
    }

    // 부장은 모든 활동의 스터디장 권한
    private void requireManager(
            Member member,
            Long activityId
    ) {
        if (member.isLeader()) {
            return;
        }

        boolean activityLeader =
                activityMemberRepository
                        .findByActivityIdAndMemberId(
                                activityId,
                                member.getId()
                        )
                        .map(m -> m.getRole() == ActivityRole.LEADER)
                        .orElse(false);

        if (!activityLeader) {
            throw error(
                    HttpStatus.FORBIDDEN,
                    "스터디장 또는 부장만 사용할 수 있는 기능입니다."
            );
        }
    }

    private void requireParticipant(
            Member member,
            Long activityId
    ) {
        if (!activityMemberRepository.existsByActivityIdAndMemberId(
                activityId,
                member.getId()
        )) {
            throw error(
                    HttpStatus.FORBIDDEN,
                    "활동 참여자만 사용할 수 있는 기능입니다."
            );
        }
    }

    // 투표형 후보 제안 및 투표 가능 기간 확인
    // 회차 날짜 기준 N일 전부터 회차 당일 15:00 전까지 허용한다.
    private boolean isVotingOpen(
            Activity activity,
            ActivitySession session,
            LocalDateTime now
    ) {
        if (activity.getTopicMode() != TopicMode.VOTE
                || session.getStatus() != SessionStatus.SCHEDULED
                || session.getTopic() != null) {
            return false;
        }

        // 투표 시작일: 회차 날짜에서 설정된 일수만큼 이전
        LocalDateTime openAt = session.getSessionDate()
                .minusDays(activity.getTopicOpenDaysBefore())
                .atStartOfDay();

        // 투표 마감: 회차 당일 오후 3시
        LocalDateTime deadline = session.getSessionDate()
                .atTime(TOPIC_VOTE_DEADLINE_HOUR, 0);

        return !now.isBefore(openAt)
                && now.isBefore(deadline);
    }

    private void requireVotingOpen(
            Activity activity,
            ActivitySession session
    ) {
        if (!isVotingOpen(
                activity,
                session,
                LocalDateTime.now(clock)
        )) {
            throw error(
                    HttpStatus.CONFLICT,
                    "투표가 열려 있는 회차가 아닙니다."
            );
        }
    }

    private void ensureCapacity(Activity activity) {
        if (activityMemberRepository.countByActivityId(
                activity.getId()
        ) >= activity.getCapacity()) {
            throw error(
                    HttpStatus.CONFLICT,
                    "모집 인원이 가득 찼습니다."
            );
        }
    }

    // 대상 전공/기수가 지정된 활동이면 해당하는 멤버만 신청 가능
    private void validateEligible(
            Member member,
            Activity activity
    ) {
        Set<Major> majors = activity.getTargetMajors();

        if (!majors.isEmpty()
                && Collections.disjoint(majors, member.getMajors())) {
            throw error(
                    HttpStatus.FORBIDDEN,
                    "대상 전공이 아닙니다."
            );
        }

        Set<Long> generationIds =
                activity.getTargetGenerationIds();

        if (!generationIds.isEmpty()
                && (member.getGeneration() == null
                || !generationIds.contains(
                member.getGeneration().getId()
        ))) {
            throw error(
                    HttpStatus.FORBIDDEN,
                    "대상 기수가 아닙니다."
            );
        }
    }

    // 기수는 같은 팀의 기수만 지정 가능
    // 한 번의 쿼리로 검증
    private void validateGenerations(
            Member member,
            Set<Long> generationIds
    ) {
        if (generationIds.isEmpty()) {
            return;
        }

        List<Generation> found =
                generationRepository.findAllById(generationIds);

        boolean valid =
                found.size() == generationIds.size()
                        && found.stream().allMatch(
                        g -> g.getTeamId().equals(
                                member.getTeamId()
                        )
                );

        if (!valid) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "존재하지 않는 기수입니다."
            );
        }
    }

    private void validatePeriod(
            LocalDate start,
            LocalDate end
    ) {
        if (start.isAfter(end)) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "시작일은 종료일보다 늦을 수 없습니다."
            );
        }

        if (ChronoUnit.DAYS.between(start, end)
                > MAX_PERIOD_DAYS) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "활동 기간은 최대 1년까지 설정할 수 있습니다."
            );
        }
    }

    // ===== 디스코드 활동 개설 카드 =====

    // 카드에 넣을 설명 최대 길이
    private static final int DISCORD_DESCRIPTION_MAX = 300;

    // 멘션(@역할)은 카드 위 글로, 나머지는 카드로 보낸다.
    // ┃ 📚 새 활동이 열렸어요 · 스터디
    // ┃ 스프링 스터디                 ← 누르면 신청 페이지로 이동
    // ┃ 설명 (300자까지)
    // ┃ 👉 신청하러 가기
    // ┃ 🔁 반복        ⏰ 시간    🗓️ 기간
    // ┃ 격주 화·목    19:00     3/2 ~ 6/30
    // ┃ 👥 모집
    // ┃ 6명 · 선착순
    // ┃ Project VOID · 오늘 오후 6:30
    private DiscordEmbed activityCreatedEmbed(Activity activity) {
        String applyUrl = frontLinks.activityApply(activity.getId());

        String description = DiscordEmbed.truncate(
                activity.getDescription() == null ? "" : activity.getDescription().strip(),
                DISCORD_DESCRIPTION_MAX);
        if (applyUrl != null) {
            String link = "**[👉 신청하러 가기](" + applyUrl + ")**";
            description = description.isEmpty() ? link : description + "\n\n" + link;
        }

        List<DiscordEmbed.Field> fields = new ArrayList<>();
        fields.add(new DiscordEmbed.Field("🔁 반복", repeatText(activity), true));
        if (activity.getRepeatTime() != null) {
            fields.add(new DiscordEmbed.Field(
                    "⏰ 시간", activity.getRepeatTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")), true));
        }
        fields.add(new DiscordEmbed.Field("🗓️ 기간", periodText(activity), true));
        fields.add(new DiscordEmbed.Field(
                "👥 모집", activity.getCapacity() + "명 · " + activity.getRecruitMode().getLabel(), true));

        String typeLabel = activity.getType() == null ? "" : " · " + activity.getType().getLabel();
        return DiscordEmbed.builder()
                .author("📚 새 활동이 열렸어요" + typeLabel)
                .title(activity.getName())
                .url(applyUrl)
                .description(description)
                .color(DiscordEmbed.COLOR_ACTIVITY)
                .fields(fields)
                .footer(DiscordEmbed.SERVICE_NAME)
                .timestamp(java.time.Instant.now(clock))
                .build();
    }

    // 예: "격주 화·목", "매월 15일", "매일"
    private static String repeatText(Activity activity) {
        RepeatType type = activity.getRepeatType();
        if (type == RepeatType.WEEKLY || type == RepeatType.BIWEEKLY) {
            return type.getLabel() + " " + activity.getRepeatDays().stream()
                    .map(d -> d.getDisplayName(java.time.format.TextStyle.SHORT, Locale.KOREAN))
                    .collect(Collectors.joining("·"));
        }
        if (type == RepeatType.MONTHLY) {
            return type.getLabel() + " " + activity.getStartDate().getDayOfMonth() + "일";
        }
        return type.getLabel();
    }

    // 시작과 종료의 연도가 다르면 연도를 붙인다. 예: 3/2 ~ 6/30, 26.3/1 ~ 27.3/1
    private static String periodText(Activity activity) {
        boolean sameYear = activity.getStartDate().getYear() == activity.getEndDate().getYear();
        java.time.format.DateTimeFormatter md = java.time.format.DateTimeFormatter.ofPattern(sameYear ? "M/d" : "yy.M/d");
        return activity.getStartDate().format(md) + " ~ " + activity.getEndDate().format(md);
    }

    // 매주/격주만 요일을 쓴다. 매일/매월은 빈 집합
    private Set<DayOfWeek> resolveRepeatDays(RepeatType repeatType, ActivityCreateRequest request) {
        if (repeatType != RepeatType.WEEKLY && repeatType != RepeatType.BIWEEKLY) {
            // 매일/매월에 요일을 보내면 의도와 다르게 무시되므로 알려준다.
            if (request.repeatDaysOfWeek() != null && !request.repeatDaysOfWeek().isEmpty()) {
                throw error(HttpStatus.BAD_REQUEST, "매일·매월 반복에는 반복 요일을 지정할 수 없습니다.");
            }
            return Set.of();
        }
        if (request.repeatDaysOfWeek() != null && !request.repeatDaysOfWeek().isEmpty()) {
            return Set.copyOf(request.repeatDaysOfWeek());
        }
        return Set.of(request.repeatDayOfWeek() == null ? DayOfWeek.WEDNESDAY : request.repeatDayOfWeek());
    }

    // 인원수와 내 참여 여부는 각각 IN/group by 한 번으로 조회
// 활동마다 쿼리가 나가지 않게 한다.
    private List<ActivitySummaryResponse> toSummaries(
            List<Activity> activities,
            Long memberId
    ) {
        if (activities.isEmpty()) {
            return List.of();
        }

        List<Long> activityIds = activities.stream()
                .map(Activity::getId)
                .toList();

        Map<Long, Long> counts = new HashMap<>();

        activityMemberRepository.countByActivityIds(activityIds)
                .forEach(c -> counts.put(
                        c.activityId(),
                        c.count()
                ));

        Set<Long> myActivityIds = new HashSet<>(
                activityMemberRepository.findActivityIdsByMemberIdAndActivityIdIn(
                        memberId,
                        activityIds
                )
        );

        return activities.stream()
                .map(a -> ActivitySummaryResponse.of(
                        a,
                        counts.getOrDefault(a.getId(), 0L),
                        myActivityIds.contains(a.getId())
                ))
                .toList();
    }

    // Collectors.toMap은 value가 null이면 NPE가 나므로 직접 담는다.
    // 이름이 null인 멤버에 대비한다.
    private Map<Long, String> memberNames(
            Set<Long> memberIds
    ) {
        Map<Long, String> names = new HashMap<>();

        if (memberIds.isEmpty()) {
            return names;
        }

        memberRepository.findAllById(memberIds)
                .forEach(m -> names.put(
                        m.getId(),
                        m.getName()
                ));

        return names;
    }

    private CustomException error(
            HttpStatus status,
            String message
    ) {
        return new CustomException(status, message);
    }
}
