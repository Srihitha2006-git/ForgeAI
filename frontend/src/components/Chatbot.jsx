import React, { useState, useEffect, useRef } from 'react';
import { chatService } from '../services/chatService';

const STARTER_PROMPTS = [
  'Can you provide the link for the Non-Stick Frying Pan?',
  'Add Wooden Study Table to my cart',
  'What is the price of the Stainless Steel Cookware Set?'
];

const INITIAL_MESSAGE = {
  id: 'welcome-msg',
  sender: 'assistant',
  text: "Hi! I'm ForgeAI, your shopping assistant. How can I help you today?",
  time: formatCurrentTime()
};

function formatCurrentTime() {
  const d = new Date();
  return d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

function renderMessageContent(text, onNavigateTo) {
  if (!text) return null;

  // Split on markdown links like [View Product →](/products/2) or [Text](/products/:id)
  const regex = /\[([^\]]+)\]\((\/products\/\d+)\)/g;
  const elements = [];
  let lastIdx = 0;
  let match;

  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIdx) {
      elements.push(text.substring(lastIdx, match.index));
    }
    const label = match[1];
    const targetUrl = match[2];
    elements.push(
      <a
        key={`link-${match.index}`}
        href={targetUrl}
        className="chatbot-inline-product-link"
        onClick={(e) => {
          e.preventDefault();
          if (onNavigateTo) {
            onNavigateTo(targetUrl);
          } else {
            window.history.pushState({}, '', targetUrl);
            window.dispatchEvent(new Event('popstate'));
          }
        }}
      >
        {label}
      </a>
    );
    lastIdx = regex.lastIndex;
  }

  if (lastIdx < text.length) {
    elements.push(text.substring(lastIdx));
  }

  return elements.length > 0 ? elements : text;
}

export default function Chatbot({
  token = null,
  user = null,
  onAuthTrigger = null,
  onCartCountChange = null,
  onShowToast = null,
  activeProductId = null,
  onNavigateTo = null
}) {
  const [isOpen, setIsOpen] = useState(false);
  const [messages, setMessages] = useState([INITIAL_MESSAGE]);
  const [input, setInput] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [conversationId, setConversationId] = useState(null);
  const [error, setError] = useState(null);
  const [lastFailedMessage, setLastFailedMessage] = useState(null);
  const messageIdCounter = useRef(1);

  const messagesEndRef = useRef(null);
  const inputRef = useRef(null);

  // Auto-scroll to latest message
  const scrollToBottom = () => {
    if (messagesEndRef.current) {
      messagesEndRef.current.scrollIntoView({ behavior: 'smooth' });
    }
  };

  useEffect(() => {
    if (isOpen) {
      scrollToBottom();
      // Auto-focus input when opened
      setTimeout(() => {
        if (inputRef.current) {
          inputRef.current.focus();
        }
      }, 150);
    }
  }, [messages, isLoading, isOpen]);

  // Handle escape key to close chat
  useEffect(() => {
    const handleKeyDown = (e) => {
      if (e.key === 'Escape' && isOpen) {
        setIsOpen(false);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen]);

  const handleSendMessage = async (textToSend, targetProductId = null) => {
    const messageText = (textToSend || input).trim();

    // Empty validation or already processing
    if (!messageText || isLoading) {
      return;
    }

    if (messageText.length > 1000) {
      setError('Message exceeds the 1,000 character limit.');
      return;
    }

    setError(null);
    setLastFailedMessage(null);

    const userMessage = {
      id: `user-msg-${messageIdCounter.current++}`,
      sender: 'user',
      text: messageText,
      time: formatCurrentTime()
    };

    setMessages((prev) => [...prev, userMessage]);
    setInput('');
    setIsLoading(true);

    const clientRequestId = `${Date.now()}-${Math.random().toString(36).substring(2, 9)}`;
    const effectiveProductId = targetProductId || activeProductId || null;

    try {
      const data = await chatService.sendMessage(messageText, conversationId, effectiveProductId, clientRequestId);

      if (data.conversationId) {
        setConversationId(data.conversationId);
      }

      // 1. Sync cart state if a shopping action modified the cart
      if (data.cartUpdated || (data.action && data.action.status === 'SUCCESS')) {
        const newCartCount = data.cartCount !== undefined ? data.cartCount : (data.action ? data.action.cartCount : null);
        if (newCartCount !== null && onCartCountChange) {
          onCartCountChange(newCartCount);
        }
        window.dispatchEvent(new CustomEvent('cart-updated', { detail: { cartCount: newCartCount } }));
        if (onShowToast) {
          onShowToast(`Added to cart: ${data.action?.productName || 'Item'}`);
        }
        if (data.action?.showCart && onNavigateTo) {
          onNavigateTo('/cart');
        }
      }

      const assistantMessage = {
        id: `reply-msg-${messageIdCounter.current++}`,
        sender: 'assistant',
        text: data.reply || "I'm here to help with any questions about ForgeAI!",
        action: data.action || null,
        requiresAuth: !!(data.requiresAuth || (data.action && data.action.status === 'AUTH_REQUIRED')),
        suggestedProducts: data.suggestedProducts || data.action?.suggestedProducts || null,
        productLinks: data.productLinks || null,
        time: formatCurrentTime()
      };

      setMessages((prev) => [...prev, assistantMessage]);
    } catch (err) {
      console.error('Chat error:', err);
      const serverMsg = err.response?.data?.error || err.response?.data?.message;
      let displayError = 'Unable to get a response from ForgeAI Assistant.';

      if (err.response?.status === 503) {
        displayError = serverMsg || 'AI assistant service is currently unconfigured or unavailable.';
      } else if (err.response?.status === 429) {
        displayError = 'Too many requests. Please wait a moment before sending another message.';
      } else if (err.response?.status === 504) {
        displayError = serverMsg || 'AI service timed out. Please try again.';
      } else if (serverMsg) {
        displayError = serverMsg;
      }

      setError(displayError);
      setLastFailedMessage(messageText);
    } finally {
      setIsLoading(false);
    }
  };

  const handleRetry = () => {
    if (lastFailedMessage) {
      handleSendMessage(lastFailedMessage);
    }
  };

  const handlePromptClick = (prompt) => {
    if (isLoading) return;
    handleSendMessage(prompt);
  };

  const handleResetChat = () => {
    setMessages([
      {
        ...INITIAL_MESSAGE,
        time: formatCurrentTime()
      }
    ]);
    setConversationId(null);
    setError(null);
    setLastFailedMessage(null);
    setInput('');
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSendMessage();
    }
  };

  return (
    <>
      {/* FLOATING ACTION BUTTON */}
      {!isOpen && (
        <button
          className="chatbot-fab"
          onClick={() => setIsOpen(true)}
          aria-label="Open ForgeAI Shopping Assistant Chat"
          title="Chat with ForgeAI Assistant"
        >
          <div className="chatbot-fab-pulse"></div>
          <svg className="chatbot-fab-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <path d="M12 2a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2 2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z" />
            <rect x="4" y="6" width="16" height="12" rx="3" />
            <circle cx="9" cy="12" r="1.5" fill="currentColor" />
            <circle cx="15" cy="12" r="1.5" fill="currentColor" />
            <path d="M10 15h4" />
          </svg>
          <span className="chatbot-fab-label">Chat with AI</span>
        </button>
      )}

      {/* FLOATING CHAT PANEL */}
      {isOpen && (
        <div
          className="chatbot-window glass-panel"
          role="dialog"
          aria-label="ForgeAI Shopping Assistant"
          aria-modal="false"
        >
          {/* HEADER */}
          <div className="chatbot-header">
            <div className="chatbot-header-left">
              <div className="chatbot-avatar">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                  <path d="M12 2a2 2 0 0 1 2 2v2a2 2 0 0 1-2 2 2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z" />
                  <rect x="4" y="6" width="16" height="12" rx="3" />
                  <circle cx="9" cy="12" r="1.5" fill="currentColor" />
                  <circle cx="15" cy="12" r="1.5" fill="currentColor" />
                  <path d="M10 15h4" />
                </svg>
              </div>
              <div className="chatbot-title-info">
                <div className="chatbot-title">
                  ForgeAI Assistant
                  <span className="chatbot-status-dot" title="Online"></span>
                </div>
                <div className="chatbot-subtitle">Your AI Shopping Guide</div>
              </div>
            </div>

            <div className="chatbot-header-actions">
              <button
                className="chatbot-action-btn"
                onClick={handleResetChat}
                title="Start New Conversation"
                aria-label="Start New Conversation"
              >
                <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                  <path d="M3 12a9 9 0 0 1 15-6.7L21 8" />
                  <path d="M21 3v5h-5" />
                  <path d="M21 12a9 9 0 0 1-15 6.7L3 16" />
                  <path d="M3 21v-5h5" />
                </svg>
              </button>
              <button
                className="chatbot-action-btn"
                onClick={() => setIsOpen(false)}
                title="Close Chat"
                aria-label="Close Chat"
              >
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
                  <line x1="18" y1="6" x2="6" y2="18" />
                  <line x1="6" y1="6" x2="18" y2="18" />
                </svg>
              </button>
            </div>
          </div>

          {/* MESSAGE STREAM */}
          <div className="chatbot-body" role="log" aria-live="polite">
            {messages.map((msg) => (
              <div
                key={msg.id}
                className={`chatbot-bubble-row ${msg.sender === 'user' ? 'user-row' : 'assistant-row'}`}
              >
                {msg.sender === 'assistant' && (
                  <div className="chatbot-bubble-avatar">
                    <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" strokeWidth="2">
                      <polygon points="12 2 2 7 12 12 22 7 12 2" />
                      <polyline points="2 17 12 22 22 17" />
                      <polyline points="2 12 12 17 22 12" />
                    </svg>
                  </div>
                )}
                <div className={`chatbot-bubble ${msg.sender === 'user' ? 'user-bubble' : 'assistant-bubble'}`}>
                  <div className="chatbot-bubble-text">
                    {renderMessageContent(msg.text, onNavigateTo)}
                  </div>

                  {/* SUCCESS BADGE */}
                  {msg.action && msg.action.status === 'SUCCESS' && (
                    <div className="chatbot-action-success-pill">
                      <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round">
                        <polyline points="20 6 9 17 4 12" />
                      </svg>
                      <span>Cart updated • {msg.action.quantity} × {msg.action.productName}</span>
                    </div>
                  )}

                  {/* CLICKABLE PRODUCT LINKS (Phase 5) */}
                  {msg.productLinks && msg.productLinks.length > 0 && (
                    <div className="chatbot-product-links-group">
                      {msg.productLinks.map((p) => {
                        const productUrl = p.url || `/products/${p.id}`;
                        const inStock = p.inStock !== false && (p.stockQuantity == null || p.stockQuantity > 0);
                        const availabilityLabel = p.stockStatus || (inStock ? 'In stock' : 'Out of stock');
                        return (
                          <div key={p.id} className="chatbot-product-card">
                            <div className="chatbot-product-card-header">
                              <span className="chatbot-product-name">{p.name}</span>
                              <span className="chatbot-product-price">₹{p.price}</span>
                            </div>
                            <div className="chatbot-product-card-body">
                              <span className={`chatbot-product-stock-tag ${inStock ? 'in-stock' : 'out-of-stock'}`}>
                                <span className="stock-dot"></span>
                                {availabilityLabel}
                              </span>
                              {p.brand && <span className="chatbot-product-brand">{p.brand}</span>}
                            </div>
                            <div className="chatbot-product-card-actions">
                              <a
                                href={productUrl}
                                className="chatbot-view-product-btn"
                                onClick={(e) => {
                                  e.preventDefault();
                                  if (onNavigateTo) {
                                    onNavigateTo(productUrl);
                                  } else {
                                    window.history.pushState({}, '', productUrl);
                                    window.dispatchEvent(new Event('popstate'));
                                  }
                                }}
                                aria-label={`View details for ${p.name}`}
                              >
                                <span>View Product</span>
                                <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
                                  <line x1="5" y1="12" x2="19" y2="12" />
                                  <polyline points="12 5 19 12 12 19" />
                                </svg>
                              </a>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  )}

                  {/* AUTH REQUIRED BUTTON */}
                  {msg.requiresAuth && onAuthTrigger && (
                    <div className="chatbot-auth-prompt">
                      <button
                        type="button"
                        className="chatbot-auth-prompt-btn"
                        onClick={() => onAuthTrigger()}
                        aria-label="Log in to add this item to your cart"
                      >
                        <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                          <path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4" />
                          <polyline points="10 17 15 12 10 7" />
                          <line x1="15" y1="12" x2="3" y2="12" />
                        </svg>
                        Log In to Add to Cart
                      </button>
                    </div>
                  )}

                  {/* DISAMBIGUATION CHOICES */}
                  {msg.suggestedProducts && msg.suggestedProducts.length > 0 && (
                    <div className="chatbot-suggestions-container">
                      <span className="chatbot-suggestions-title">Matching products:</span>
                      <div className="chatbot-suggestions-chips">
                        {msg.suggestedProducts.map((p) => (
                          <button
                            key={p.id}
                            type="button"
                            className="chatbot-suggestion-chip"
                            onClick={() => handleSendMessage(`Add ${p.name} to my cart`, p.id)}
                            disabled={isLoading}
                            title={`Add ${p.name} to cart`}
                          >
                            <span className="chip-name">{p.name}</span>
                            <span className="chip-price">₹{p.price}</span>
                          </button>
                        ))}
                      </div>
                    </div>
                  )}

                  <span className="chatbot-bubble-time">{msg.time}</span>
                </div>
              </div>
            ))}

            {/* STARTER PROMPTS (shown if only initial message is present) */}
            {messages.length === 1 && !isLoading && (
              <div className="chatbot-starter-container">
                <span className="chatbot-starter-label">Try asking:</span>
                <div className="chatbot-starter-chips">
                  {STARTER_PROMPTS.map((prompt, idx) => (
                    <button
                      key={idx}
                      className="chatbot-starter-chip"
                      onClick={() => handlePromptClick(prompt)}
                      disabled={isLoading}
                    >
                      {prompt}
                    </button>
                  ))}
                </div>
              </div>
            )}

            {/* LOADING TYPING INDICATOR */}
            {isLoading && (
              <div className="chatbot-bubble-row assistant-row">
                <div className="chatbot-bubble-avatar">
                  <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" strokeWidth="2">
                    <polygon points="12 2 2 7 12 12 22 7 12 2" />
                    <polyline points="2 17 12 22 22 17" />
                    <polyline points="2 12 12 17 22 12" />
                  </svg>
                </div>
                <div className="chatbot-bubble assistant-bubble typing-indicator-bubble">
                  <div className="typing-dot"></div>
                  <div className="typing-dot"></div>
                  <div className="typing-dot"></div>
                </div>
              </div>
            )}

            {/* ERROR BANNER WITH RETRY */}
            {error && (
              <div className="chatbot-error-banner" role="alert">
                <div className="chatbot-error-text">
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                    <circle cx="12" cy="12" r="10" />
                    <line x1="12" y1="8" x2="12" y2="12" />
                    <line x1="12" y1="16" x2="12.01" y2="16" />
                  </svg>
                  <span>{error}</span>
                </div>
                {lastFailedMessage && (
                  <button
                    className="chatbot-retry-btn"
                    onClick={handleRetry}
                    disabled={isLoading}
                    aria-label="Retry sending last message"
                  >
                    Retry
                  </button>
                )}
              </div>
            )}

            <div ref={messagesEndRef} />
          </div>

          {/* FOOTER / INPUT FORM */}
          <form
            className="chatbot-footer"
            onSubmit={(e) => {
              e.preventDefault();
              handleSendMessage();
            }}
          >
            <div className="chatbot-input-wrapper">
              <textarea
                ref={inputRef}
                className="chatbot-input"
                rows={1}
                placeholder="Type your message..."
                value={input}
                maxLength={1000}
                onChange={(e) => setInput(e.target.value)}
                onKeyDown={handleKeyDown}
                disabled={isLoading}
                aria-label="Message to ForgeAI Assistant"
              />
              <button
                type="submit"
                className="chatbot-send-btn"
                disabled={!input.trim() || isLoading}
                aria-label="Send message"
                title="Send message (Enter)"
              >
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
                  <line x1="22" y1="2" x2="11" y2="13" />
                  <polygon points="22 2 15 22 11 13 2 9 22 2" />
                </svg>
              </button>
            </div>
            <div className="chatbot-footer-caption">
              <span>Press Enter to send, Shift+Enter for new line</span>
              {input.length > 800 && (
                <span className="chatbot-char-count">{input.length}/1000</span>
              )}
            </div>
          </form>
        </div>
      )}
    </>
  );
}
