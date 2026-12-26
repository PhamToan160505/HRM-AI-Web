package com.hrm.telegram;

import com.hrm.exception.AppException;
import com.hrm.request.service.EmployeeRequestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.telegram.telegrambots.meta.api.methods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Chat;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HrmTelegramBotTest {

    private final TelegramHrmDataService dataService = mock(TelegramHrmDataService.class);
    private final TelegramAiConversationService aiConversation = mock(TelegramAiConversationService.class);
    private final List<String> replies = new ArrayList<>();
    private HrmTelegramBot bot;

    @BeforeEach
    void setUp() {
        TelegramBotProperties properties = new TelegramBotProperties();
        properties.setBotToken("1:test");
        properties.setBotUsername("test_bot");
        properties.setGroupChatId("-1");
        properties.setUserIdMap(new HashMap<>(Map.of("sep", 5L)));
        bot = new HrmTelegramBot(properties, dataService, aiConversation) {
            @Override
            public <T extends Serializable, M extends BotApiMethod<T>> T execute(M method) {
                if (method instanceof SendMessage message) replies.add(message.getText());
                return null;
            }
        };
    }

    @Test
    void alwaysRepliesWhenHandlingFails() {
        when(dataService.approveRequestById(any(), any(), any())).thenThrow(new IllegalStateException("rollback-only"));
        when(aiConversation.chat(anyString(), anyString(), anyString(), eq(5L))).thenThrow(new IllegalStateException("db"));

        bot.onUpdateReceived(message("/duyet 3"));
        bot.onUpdateReceived(message("Hôm nay ai đi muộn?"));

        assertEquals(2, replies.size());
        assertTrue(replies.stream().allMatch(r -> r.contains("Có lỗi khi xử lý yêu cầu")));
    }

    @Test
    void keepsOriginalCaseOfRejectReason() {
        when(dataService.rejectRequestById(eq(5L), eq(7L), eq("Phòng Nhân sự đang thiếu người"))).thenReturn("ok");

        bot.onUpdateReceived(message("/TUCHOI@Test_Bot 7 Phòng Nhân sự đang thiếu người"));

        assertEquals(List.of("ok"), replies);
    }

    @Test
    void approvalErrorsAreReturnedAsReasonWithoutOuterTransaction() throws Exception {
        EmployeeRequestService requestService = mock(EmployeeRequestService.class);
        when(requestService.approveRequest(any(), any(), any())).thenThrow(AppException.forbidden("Không đủ quyền"));
        TelegramHrmDataService service = new TelegramHrmDataService(null, null, null, null, null, null, null, requestService);

        assertEquals("❌ Không thể duyệt đơn #3: Không đủ quyền", service.approveRequestById(1L, 3L, null));
        for (String method : List.of("approveRequestById", "rejectRequestById")) {
            Transactional tx = TelegramHrmDataService.class.getMethod(method, Long.class, Long.class, String.class)
                    .getAnnotation(Transactional.class);
            assertEquals(Propagation.NOT_SUPPORTED, tx.propagation());
        }
    }

    private Update message(String text) {
        User from = new User(1L, "Sếp", false);
        from.setUserName("sep");
        Message message = new Message();
        message.setMessageId(1);
        message.setChat(new Chat(-1L, "group"));
        message.setFrom(from);
        message.setText(text);
        Update update = new Update();
        update.setMessage(message);
        return update;
    }
}
