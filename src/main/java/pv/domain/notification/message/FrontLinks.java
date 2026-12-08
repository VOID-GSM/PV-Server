package pv.domain.notification.message;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// 디스코드 카드에 넣을 프론트 페이지 링크.
// 프론트 주소(app.front-url)가 비어 있으면 모두 null을 돌려주고, 카드에는 링크를 붙이지 않는다.
@Component
public class FrontLinks {

    private final String baseUrl;

    public FrontLinks(@Value("${app.front-url:}") String frontUrl) {
        String url = frontUrl == null ? "" : frontUrl.strip();
        this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    // 활동 상세
    public String activity(Long activityId) {
        return link("/activity/" + activityId);
    }

    // 활동 상세 + 신청 확인 창
    public String activityApply(Long activityId) {
        return link("/activity/" + activityId + "?apply=true");
    }

    // 과제 화면 (상세 페이지 없이 한 화면에서 탭으로 제출)
    public String assignments() {
        return link("/assignments");
    }

    private String link(String path) {
        return baseUrl.isEmpty() ? null : baseUrl + path;
    }
}
