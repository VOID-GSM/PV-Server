package pv.domain.notification.event;

import pv.domain.notification.message.DiscordEmbed;

import java.util.Set;

// 디스코드로 보낼 메시지. 실제로 알림을 울릴 대상(everyone / 역할 / 사용자)만 명시해서 담는다.
// message에는 멘션을, embed에는 카드 내용을 담는다. embed는 없을 수 있다.
public record DiscordNoticeEvent(
        Long teamId,
        String message,
        boolean mentionEveryone,
        Set<String> roleIds,
        Set<String> userIds,
        DiscordEmbed embed
) {
    public DiscordNoticeEvent {
        message = message == null ? "" : message;
        roleIds = roleIds == null ? Set.of() : Set.copyOf(roleIds);
        userIds = userIds == null ? Set.of() : Set.copyOf(userIds);
    }

    // 카드 없이 글만 보내는 메시지
    public DiscordNoticeEvent(Long teamId, String message, boolean mentionEveryone,
                              Set<String> roleIds, Set<String> userIds) {
        this(teamId, message, mentionEveryone, roleIds, userIds, null);
    }

    // 멘션 없이 보내는 메시지
    public DiscordNoticeEvent(Long teamId, String message) {
        this(teamId, message, false, Set.of(), Set.of(), null);
    }
}
