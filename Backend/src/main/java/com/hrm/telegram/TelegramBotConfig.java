package com.hrm.telegram;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.generics.BotSession;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

/**
 * Đăng ký HrmTelegramBot vào TelegramBotsApi để bắt đầu Long Polling.
 *
 * <p>Chỉ bật bot khi ứng dụng đã khởi động <b>thành công</b> ({@link ApplicationReadyEvent}) và
 * dừng phiên bot khi ứng dụng tắt. Trước đây bot được bật ở {@code @PostConstruct}: nếu Spring khởi động
 * lỗi (vd. trùng cổng 8080) thì luồng long polling vẫn chạy và giữ JVM sống ngầm — tiến trình "ma" này
 * tranh tin nhắn với backend thật, khiến bot im lặng rồi trả lời dồn một loạt.</p>
 *
 * <p>Telegram chỉ cho <b>một</b> tiến trình long polling trên mỗi bot token. Các môi trường chạy thử /
 * QC / máy thành viên khác cần đặt {@code TELEGRAM_ENABLED=false}.</p>
 */
@Slf4j
@Configuration
public class TelegramBotConfig {

    private final HrmTelegramBot hrmTelegramBot;
    private final TelegramBotProperties properties;
    private volatile BotSession botSession;

    public TelegramBotConfig(@Autowired(required = false) HrmTelegramBot hrmTelegramBot,
                              TelegramBotProperties properties) {
        this.hrmTelegramBot = hrmTelegramBot;
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void registerBot() {
        if (!properties.isEnabled()) {
            log.info("Telegram bot đang TẮT (app.telegram.enabled=false / TELEGRAM_ENABLED=false) — không bật long polling.");
            return;
        }
        if (hrmTelegramBot == null) {
            log.warn("⚠️ HrmTelegramBot bean is not present. Skipping Telegram bot registration.");
            return;
        }
        if (botSession != null && botSession.isRunning()) {
            return;
        }

        String token = properties.getBotToken();
        if (token == null || token.isBlank() || "YOUR_BOT_TOKEN_HERE".equalsIgnoreCase(token.trim())) {
            log.warn("⚠️ Telegram Bot Token is missing or default placeholder. Skipping Telegram bot registration.");
            return;
        }

        try {
            TelegramBotsApi botsApi = new TelegramBotsApi(DefaultBotSession.class);
            botSession = botsApi.registerBot(hrmTelegramBot);
            log.info("✅ Telegram Bot @{} registered successfully and Long Polling started! "
                    + "(Lưu ý: chỉ MỘT tiến trình được chạy bot này; nơi khác đặt TELEGRAM_ENABLED=false)",
                    properties.getBotUsername());
        } catch (Throwable e) {
            log.error("⚠️ Unable to start Telegram bot (Backend will continue running normally): {}", e.getMessage());
        }
    }

    /** Dừng long polling khi ứng dụng tắt để luồng bot không giữ JVM sống. */
    @PreDestroy
    public synchronized void stopBot() {
        BotSession session = botSession;
        botSession = null;
        if (session != null && session.isRunning()) {
            try {
                session.stop();
                log.info("Telegram bot long polling đã dừng.");
            } catch (Throwable e) {
                log.warn("Không dừng được phiên Telegram bot: {}", e.getMessage());
            }
        }
    }
}
