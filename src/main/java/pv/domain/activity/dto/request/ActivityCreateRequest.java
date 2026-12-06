package pv.domain.activity.dto.request;

import jakarta.validation.constraints.*;
import pv.domain.activity.entity.ActivityType;
import pv.domain.activity.entity.RecruitMode;
import pv.domain.activity.entity.RepeatType;
import pv.domain.activity.entity.TopicMode;
import pv.domain.member.entity.Major;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;

public record ActivityCreateRequest(
        @NotNull ActivityType type,
        @NotBlank @Size(max = 100) String name,
        @Size(max = 2000) String description,
        @Size(max = 10) Set<Major> targetMajors,
        @Size(max = 20) Set<Long> targetGenerationIds,
        @NotNull @Min(1) @Max(200) Integer capacity,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        DayOfWeek repeatDayOfWeek,           // (기존) 매주 반복 요일 하나. repeatDaysOfWeek가 있으면 무시
        RepeatType repeatType,               // 반복 종류 (없으면 매주)
        @Size(max = 7) Set<DayOfWeek> repeatDaysOfWeek,  // 매주/격주 반복 요일 (여러 개)
        LocalTime repeatTime,
        @NotNull RecruitMode recruitMode,
        @NotNull TopicMode topicMode,
        @Min(0) @Max(30) Integer topicOpenDaysBefore,

        // 알림 채널에서 '디스코드 웹훅'을 선택했는지 (값이 없으면 false)
        boolean discordEnabled
) {
}