package pv.domain.activity.service;

import pv.domain.activity.entity.RepeatType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// 활동 기간(시작일~종료일) 안에서 반복 규칙에 맞는 회차 날짜를 계산한다. (외부 의존 없는 순수 계산)
public final class RepeatSchedule {

    private RepeatSchedule() {
    }

    // 시작일·종료일 포함, 오름차순. days는 매주/격주에서만 사용한다.
    public static List<LocalDate> dates(LocalDate start, LocalDate end, RepeatType type, Set<DayOfWeek> days) {
        List<LocalDate> dates = new ArrayList<>();

        switch (type) {
            case DAILY -> {
                for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                    dates.add(d);
                }
            }
            case WEEKLY, BIWEEKLY -> {
                // 시작일이 있는 주(월요일 시작)를 기준으로 1주 또는 2주 간격
                int intervalWeeks = type == RepeatType.BIWEEKLY ? 2 : 1;
                List<DayOfWeek> sortedDays = days.stream().sorted().toList();
                for (LocalDate week = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                     !week.isAfter(end);
                     week = week.plusWeeks(intervalWeeks)) {
                    for (DayOfWeek day : sortedDays) {
                        LocalDate d = week.with(TemporalAdjusters.nextOrSame(day));
                        if (!d.isBefore(start) && !d.isAfter(end)) {
                            dates.add(d);
                        }
                    }
                }
            }
            case MONTHLY -> {
                // 시작일과 같은 날짜, 그 날짜가 없는 달은 그 달 마지막 날
                int dayOfMonth = start.getDayOfMonth();
                for (YearMonth month = YearMonth.from(start); ; month = month.plusMonths(1)) {
                    LocalDate d = month.atDay(Math.min(dayOfMonth, month.lengthOfMonth()));
                    if (d.isAfter(end)) {
                        break;
                    }
                    dates.add(d);
                }
            }
        }

        return dates;
    }
}
