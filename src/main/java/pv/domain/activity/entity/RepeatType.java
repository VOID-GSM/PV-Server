package pv.domain.activity.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// 활동 회차 반복 규칙
@Getter
@RequiredArgsConstructor
public enum RepeatType {
    DAILY("매일"),
    WEEKLY("매주"),      // 선택한 요일마다
    BIWEEKLY("격주"),    // 시작일이 있는 주를 기준으로 2주마다 선택한 요일
    MONTHLY("매월");     // 시작일과 같은 날짜 (없는 달은 그 달 마지막 날)

    private final String label;
}
