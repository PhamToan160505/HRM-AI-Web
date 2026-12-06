import React, { useState, useEffect, useLayoutEffect, useRef, useCallback } from 'react';
import { MessageSquare, X, Send, User, Bot, Loader2, Trash2, RotateCcw } from 'lucide-react';
import ReactMarkdown from 'react-markdown';
import { useAuth } from '../../context/AuthContext';
import { default as api, apiAi } from '../../services/api';

const MANAGER_SUGGESTIONS = [
  'Phòng tôi có bao nhiêu dự án đang triển khai?',
  'Phòng tôi có bao nhiêu nhân sự?',
  'Hôm nay phòng tôi có mấy người đi làm?',
  'Báo cáo lương tháng này đã duyệt chưa?',
  'Quy trình duyệt yêu cầu tuyển dụng?',
];

const EMPLOYEE_SUGGESTIONS = [
  'Dự án và task của tôi',
  'Chấm công tháng này của tôi',
  'Trạng thái đơn từ của tôi',
  'Phòng tôi có bao nhiêu người?',
  'Chức năng chính của hệ thống là gì?',
];

const ChatWidget = () => {
  const { user } = useAuth();
  const [isOpen, setIsOpen] = useState(false);
  const [messages, setMessages] = useState([]);
  const [inputValue, setInputValue] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [clearing, setClearing] = useState(false);
  const messagesContainerRef = useRef(null);
  const messagesEndRef = useRef(null);
  const pendingInstantScrollRef = useRef(false);
  const currentUserId = user?.userId ?? user?.id;

  const scrollToBottom = useCallback((instant = false) => {
    const container = messagesContainerRef.current;
    if (!container) {
      messagesEndRef.current?.scrollIntoView({ behavior: instant ? 'auto' : 'smooth' });
      return;
    }
    if (instant) {
      container.scrollTop = container.scrollHeight;
      requestAnimationFrame(() => {
        if (messagesContainerRef.current) {
          messagesContainerRef.current.scrollTop = messagesContainerRef.current.scrollHeight;
        }
        requestAnimationFrame(() => {
          if (messagesContainerRef.current) {
            messagesContainerRef.current.scrollTop = messagesContainerRef.current.scrollHeight;
          }
        });
      });
    } else {
      container.scrollTo({ top: container.scrollHeight, behavior: 'smooth' });
    }
  }, []);

  const fetchHistory = useCallback(async () => {
    try {
      const res = await api.get('/api/chat/history');
      if (res.data?.success) {
        pendingInstantScrollRef.current = true;
        setMessages(res.data.data || []);
      }
    } catch (err) {
      console.error('Lỗi khi lấy lịch sử chat', err);
    }
  }, []);

  // Reset hội thoại khi đổi tài khoản đăng nhập
  useEffect(() => {
    setMessages([]);
  }, [currentUserId]);

  useEffect(() => {
    if (isOpen && user && messages.length === 0) {
      fetchHistory();
    }
  }, [isOpen, user, messages.length, fetchHistory]);

  // Tự động cuộn ngay xuống dòng chat mới nhất khi mở Chatbot hoặc khi lịch sử vừa tải xong
  useLayoutEffect(() => {
    if (!isOpen) return;
    const instant = pendingInstantScrollRef.current;
    pendingInstantScrollRef.current = false;
    scrollToBottom(instant);
  }, [isOpen, messages, isLoading, scrollToBottom]);

  const sendMessageText = useCallback(
    async (rawText) => {
      const text = String(rawText || '').trim();
      if (!text || isLoading) return;

      const userMessage = {
        role: 'user',
        content: text,
        createdAt: new Date().toISOString(),
      };

      setMessages((prev) => [...prev, userMessage]);
      setInputValue('');
      setIsLoading(true);

      try {
        const res = await apiAi.post('/api/chat/ask', { message: text });
        if (res.data?.success) {
          const content = res.data.data || '';
          const isFallback =
            Boolean(res.data.fallback) ||
            res.data.source === 'FALLBACK' ||
            String(content).includes('Chế độ dự phòng cục bộ');
          const botMessage = {
            role: 'model',
            content,
            createdAt: new Date().toISOString(),
            isFallback,
          };
          setMessages((prev) => [...prev, botMessage]);
        } else {
          throw new Error(res.data?.message || 'Yêu cầu thất bại');
        }
      } catch {
        const errorMessage = {
          role: 'model',
          content:
            'Không thể kết nối máy chủ HRM AI lúc này. Bạn hãy kiểm tra kết nối mạng hoặc bấm **Thử lại** sau ít giây nhé.',
          createdAt: new Date().toISOString(),
          isError: true,
          retryText: text,
        };
        setMessages((prev) => [...prev, errorMessage]);
      } finally {
        setIsLoading(false);
      }
    },
    [isLoading]
  );

  const handleSendMessage = (e) => {
    e.preventDefault();
    sendMessageText(inputValue);
  };

  const handleClearHistory = async () => {
    if (clearing || isLoading || messages.length === 0) return;
    setClearing(true);
    try {
      await api.delete('/api/chat/history');
      setMessages([]);
    } catch (err) {
      console.error('Lỗi xóa lịch sử chat', err);
    } finally {
      setClearing(false);
    }
  };

  const suggestions =
    user?.role === 'TRUONG_PHONG' ||
    user?.role === 'GIAM_DOC_PHONG_BAN' ||
    user?.role === 'CEO' ||
    user?.role === 'ADMIN'
      ? MANAGER_SUGGESTIONS
      : EMPLOYEE_SUGGESTIONS;

  if (!user) return null;

  return (
    <div className="fixed bottom-6 right-6 z-50 flex flex-col items-end">
      {/* Cửa sổ Chat */}
      {isOpen && (
        <div className="w-80 sm:w-96 bg-white rounded-2xl shadow-2xl border border-slate-200 overflow-hidden flex flex-col mb-4 h-[520px] max-h-[82vh]">
          {/* Header */}
          <div className="bg-[#0F2557] text-white px-4 py-3.5 flex justify-between items-center shadow-sm z-10">
            <div className="flex items-center gap-2.5 min-w-0">
              <div className="size-8 bg-white/15 rounded-xl flex items-center justify-center shrink-0">
                <Bot size={18} className="text-white" />
              </div>
              <div className="min-w-0">
                <h3 className="font-bold text-sm leading-tight truncate">HRM AI Assistant</h3>
                <p className="text-[11px] text-blue-200 truncate">Trợ lý nhân sự & dữ liệu cá nhân</p>
              </div>
            </div>
            <div className="flex items-center gap-1 shrink-0">
              {messages.length > 0 && (
                <button
                  type="button"
                  onClick={handleClearHistory}
                  disabled={clearing || isLoading}
                  title="Xóa lịch sử trò chuyện"
                  aria-label="Xóa lịch sử trò chuyện"
                  className="p-1.5 hover:bg-white/15 rounded-lg transition-colors cursor-pointer disabled:opacity-40"
                >
                  <Trash2 size={15} />
                </button>
              )}
              <button
                type="button"
                onClick={() => setIsOpen(false)}
                aria-label="Đóng cửa sổ trợ lý AI"
                className="p-1.5 hover:bg-white/15 rounded-lg transition-colors cursor-pointer"
              >
                <X size={18} />
              </button>
            </div>
          </div>

          {/* Messages Area */}
          <div
            ref={messagesContainerRef}
            className="flex-1 overflow-y-auto p-4 space-y-3.5 bg-slate-50 custom-scrollbar"
          >
            {messages.length === 0 && !isLoading && (
              <div className="text-center text-slate-500 text-xs mt-8 px-4 space-y-2">
                <div className="size-11 rounded-2xl bg-blue-50 text-[#0F2557] border border-blue-100 mx-auto flex items-center justify-center">
                  <Bot size={22} />
                </div>
                <p className="font-bold text-slate-800 text-sm">Xin chào {user.hoTen}!</p>
                <p className="leading-relaxed text-slate-500">
                  Hỏi tôi về nhân sự phòng ban, báo cáo lương, chấm công, đơn từ, dự án & quy trình HRM AI.
                </p>
              </div>
            )}

            {messages.map((msg, idx) => {
              const isUser = msg.role === 'user';
              const isFallback =
                !isUser &&
                (Boolean(msg.isFallback) ||
                  String(msg.content || '').includes('Chế độ dự phòng cục bộ'));
              return (
                <div key={idx} className={`flex ${isUser ? 'justify-end' : 'justify-start'}`}>
                  <div className={`flex max-w-[88%] ${isUser ? 'flex-row-reverse' : 'flex-row'} items-end gap-2`}>
                    <div
                      className={`size-6 rounded-full flex items-center justify-center shrink-0 ${
                        isUser
                          ? 'bg-slate-200 text-slate-600'
                          : 'bg-blue-100 text-[#0F2557] border border-blue-200/70'
                      }`}
                    >
                      {isUser ? <User size={13} /> : <Bot size={13} />}
                    </div>
                    <div
                      className={`px-3.5 py-2.5 rounded-2xl text-[13px] shadow-2xs space-y-1.5 ${
                        isUser
                          ? 'bg-[#0F2557] text-white rounded-br-sm'
                          : msg.isError
                            ? 'bg-rose-50 text-rose-700 border border-rose-200 rounded-bl-sm'
                            : 'bg-white border border-slate-200/80 text-slate-800 rounded-bl-sm'
                      }`}
                    >
                      {isFallback && (
                        <div className="flex items-center">
                          <span className="inline-flex items-center px-1.5 py-0.5 rounded bg-slate-100 text-slate-600 border border-slate-200 text-[10px] font-semibold">
                            Chế độ dự phòng cục bộ
                          </span>
                        </div>
                      )}

                      {isUser ? (
                        <span className="whitespace-pre-wrap break-words">{msg.content}</span>
                      ) : (
                        <div className="prose prose-sm max-w-none text-[13px] leading-relaxed prose-p:my-1 prose-ul:my-1 prose-ol:my-1 prose-li:my-0.5 prose-hr:my-2 prose-strong:text-slate-900">
                          <ReactMarkdown>{msg.content || ''}</ReactMarkdown>
                        </div>
                      )}

                      {msg.isError && msg.retryText && (
                        <button
                          type="button"
                          onClick={() => sendMessageText(msg.retryText)}
                          disabled={isLoading}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-white border border-rose-200 text-rose-700 hover:bg-rose-100/60 text-[11px] font-bold transition-colors cursor-pointer"
                        >
                          <RotateCcw size={11} />
                          <span>Thử lại</span>
                        </button>
                      )}
                    </div>
                  </div>
                </div>
              );
            })}

            {isLoading && (
              <div className="flex justify-start">
                <div className="flex flex-row items-end gap-2">
                  <div className="size-6 rounded-full bg-blue-100 text-[#0F2557] border border-blue-200/70 flex items-center justify-center shrink-0">
                    <Bot size={13} />
                  </div>
                  <div className="px-3.5 py-2.5 bg-white border border-slate-200/80 rounded-2xl rounded-bl-sm shadow-2xs flex items-center gap-1.5 text-xs text-slate-500">
                    <span className="inline-flex gap-0.5">
                      <span className="size-1.5 bg-[#1E3A8A] rounded-full animate-pulse" />
                      <span className="size-1.5 bg-[#1E3A8A] rounded-full animate-pulse [animation-delay:150ms]" />
                      <span className="size-1.5 bg-[#1E3A8A] rounded-full animate-pulse [animation-delay:300ms]" />
                    </span>
                    <span>Đang tổng hợp...</span>
                  </div>
                </div>
              </div>
            )}
            <div ref={messagesEndRef} />
          </div>

          {/* Input Area */}
          <div className="bg-white border-t border-slate-200 flex flex-col">
            {messages.length === 0 && !isLoading && (
              <div className="flex gap-1.5 overflow-x-auto px-3 py-2 border-b border-slate-100">
                {suggestions.map((sug, i) => (
                  <button
                    key={i}
                    type="button"
                    onClick={() => sendMessageText(sug)}
                    className="whitespace-nowrap px-2.5 py-1 bg-blue-50 hover:bg-blue-100 text-[#0F2557] rounded-full text-[11px] font-semibold transition-colors border border-blue-200/70 cursor-pointer shrink-0"
                  >
                    {sug}
                  </button>
                ))}
              </div>
            )}

            <div className="p-3">
              <form id="chat-form" onSubmit={handleSendMessage} className="flex gap-2">
                <input
                  type="text"
                  value={inputValue}
                  onChange={(e) => setInputValue(e.target.value)}
                  placeholder="Nhập câu hỏi của bạn..."
                  className="flex-1 bg-slate-50 border border-slate-200 text-xs sm:text-sm rounded-full px-4 py-2 focus:outline-none focus:bg-white focus:border-[#1E3A8A] focus:ring-2 focus:ring-blue-500/15 transition-colors"
                  disabled={isLoading}
                />
                <button
                  type="submit"
                  disabled={!inputValue.trim() || isLoading}
                  aria-label="Gửi tin nhắn"
                  className="size-10 rounded-full bg-[#0F2557] text-white flex items-center justify-center shrink-0 disabled:bg-slate-300 disabled:cursor-not-allowed hover:bg-[#1E3A8A] transition-colors shadow-xs cursor-pointer"
                >
                  {isLoading ? <Loader2 size={17} className="animate-spin" /> : <Send size={16} />}
                </button>
              </form>
            </div>
          </div>
        </div>
      )}

      {/* Bong bóng nổi (FAB) */}
      {!isOpen && (
        <button
          type="button"
          onClick={() => {
            pendingInstantScrollRef.current = true;
            setIsOpen(true);
          }}
          aria-label="Mở HRM AI Assistant"
          className="size-14 bg-[#0F2557] text-white rounded-full flex items-center justify-center shadow-lg hover:bg-[#1E3A8A] hover:scale-105 transition-all duration-200 relative cursor-pointer"
        >
          <MessageSquare size={24} />
          <span className="absolute -top-0.5 -right-0.5 size-3 bg-emerald-400 rounded-full border-2 border-white" />
        </button>
      )}
    </div>
  );
};

export default ChatWidget;
