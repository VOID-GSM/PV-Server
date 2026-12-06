package pv.domain.activity.service;

import org.junit.jupiter.api.Test;
import pv.domain.activity.entity.RepeatType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;

class RepeatScheduleTest {

    private static LocalDate d(int year, int month, int day) {
        return LocalDate.of(year, month, day);
    }

    @Test
    void 격주_월수_시작일이_수요일이면_시작주의_월요일은_제외되고_2주뒤_월요일은_포함된다() {
        // 2026-12-02는 수요일
        List<LocalDate> dates = RepeatSchedule.dates(
                d(2026, 12, 2), d(2026, 12, 31), RepeatType.BIWEEKLY, Set.of(MONDAY, WEDNESDAY));

        assertThat(dates).containsExactly(
                d(2026, 12, 2),                   // 시작 주: 월(11/30)은 시작일 이전이라 제외
                d(2026, 12, 14), d(2026, 12, 16), // 2주 뒤
                d(2026, 12, 28), d(2026, 12, 30)  // 4주 뒤
        );
    }

    @Test
    void 매월_31일_시작이면_없는_달은_말일로_생성된다() {
        List<LocalDate> dates = RepeatSchedule.dates(
                d(2027, 1, 31), d(2027, 4, 30), RepeatType.MONTHLY, Set.of());

        assertThat(dates).containsExactly(
                d(2027, 1, 31), d(2027, 2, 28), d(2027, 3, 31), d(2027, 4, 30));
    }

    @Test
    void 매일은_시작일과_종료일을_모두_포함한다() {
        List<LocalDate> dates = RepeatSchedule.dates(
                d(2026, 12, 30), d(2027, 1, 2), RepeatType.DAILY, Set.of());

        assertThat(dates).containsExactly(
                d(2026, 12, 30), d(2026, 12, 31), d(2027, 1, 1), d(2027, 1, 2));
    }

    @Test
    void 매주_단일요일은_기존_계산과_결과가_같다() {
        LocalDate start = d(2026, 3, 5);
        LocalDate end = d(2026, 12, 20);

        for (DayOfWeek day : DayOfWeek.values()) {
            assertThat(RepeatSchedule.dates(start, end, RepeatType.WEEKLY, Set.of(day)))
                    .as("요일 %s", day)
                    .isEqualTo(legacyWeekly(start, end, day));
        }
    }

    // 반복 규칙 확장 전 ActivityService의 매주 회차 계산
    private static List<LocalDate> legacyWeekly(LocalDate start, LocalDate end, DayOfWeek day) {
        List<LocalDate> dates = new ArrayList<>();
        for (LocalDate d = start.with(TemporalAdjusters.nextOrSame(day)); !d.isAfter(end); d = d.plusWeeks(1)) {
            dates.add(d);
        }
        return dates;
    }
}
