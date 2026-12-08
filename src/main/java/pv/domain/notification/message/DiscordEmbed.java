package pv.domain.notification.message;

import lombok.Builder;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 디스코드 임베드(카드) 한 장. 비어 있는 값은 보내지 않는다.
@Builder
public record DiscordEmbed(
        String author,
        String title,
        String url,
        String description,
        int color,
        List<Field> fields,
        String footer,
        Instant timestamp
) {

    // 카드 왼쪽 띠 색
    public static final int COLOR_ACTIVITY = 0x7C5CFF;        // 활동 개설: 보라
    public static final int COLOR_NOTICE = 0x3B82F6;          // 공지: 파랑
    public static final int COLOR_ACTIVITY_NOTICE = 0x22C55E; // 활동 공지: 초록
    public static final int COLOR_ASSIGNMENT = 0xF97316;      // 과제 미제출: 주황

    // 카드 맨 아래 서비스 이름
    public static final String SERVICE_NAME = "Project VOID";

    // 디스코드 제한
    private static final int MAX_AUTHOR = 256;
    private static final int MAX_TITLE = 256;
    private static final int MAX_DESCRIPTION = 4096;
    private static final int MAX_FIELDS = 25;
    private static final int MAX_FIELD_NAME = 256;
    private static final int MAX_FIELD_VALUE = 1024;
    private static final int MAX_FOOTER = 2048;

    public record Field(String name, String value, boolean inline) {
    }

    public DiscordEmbed {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }

    // 웹훅 요청 본문의 embeds 항목 하나
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (hasText(author)) {
            payload.put("author", Map.of("name", truncate(author, MAX_AUTHOR)));
        }
        if (hasText(title)) {
            payload.put("title", truncate(title, MAX_TITLE));
        }
        if (hasText(url)) {
            payload.put("url", url);
        }
        if (hasText(description)) {
            payload.put("description", truncate(description, MAX_DESCRIPTION));
        }
        payload.put("color", color);

        List<Map<String, Object>> fieldPayloads = fields.stream()
                .filter(f -> hasText(f.name()) && hasText(f.value()))
                .limit(MAX_FIELDS)
                .map(f -> Map.<String, Object>of(
                        "name", truncate(f.name(), MAX_FIELD_NAME),
                        "value", truncate(f.value(), MAX_FIELD_VALUE),
                        "inline", f.inline()))
                .toList();
        if (!fieldPayloads.isEmpty()) {
            payload.put("fields", fieldPayloads);
        }

        if (hasText(footer)) {
            payload.put("footer", Map.of("text", truncate(footer, MAX_FOOTER)));
        }
        if (timestamp != null) {
            payload.put("timestamp", timestamp.toString());
        }
        return payload;
    }

    // 이모지가 반으로 잘리지 않도록 글자(코드포인트) 기준으로 자른다. 넘치면 끝에 …
    public static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        if (text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        int end = text.offsetByCodePoints(0, max - 1);
        return text.substring(0, end) + "…";
    }

    private static boolean hasText(String text) {
        return text != null && !text.isBlank();
    }
}
