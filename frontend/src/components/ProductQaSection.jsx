import React, { useState, useRef, useEffect } from 'react';
import { chatService } from '../services/chatService';

export default function ProductQaSection({ productId, product, token, onAuthTrigger }) {
  const [qaList, setQaList] = useState([]);
  const [input, setInput] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState(null);
  const [isAuthError, setIsAuthError] = useState(false);
  const [lastFailedQuestion, setLastFailedQuestion] = useState(null);
  const [conversationId, setConversationId] = useState(null);
  const qaBottomRef = useRef(null);
  const inputRef = useRef(null);

  // Dynamic suggested prompts tailored to the product
  const suggestedPrompts = [
    'Is this item currently in stock?',
    'What are the key specifications and features?',
    'What is the return and shipping policy for this product?',
    'What brand and category does this belong to?'
  ];

  // Auto-scroll to latest Q&A entry
  useEffect(() => {
    if (qaList.length > 0 || isLoading) {
      qaBottomRef.current?.scrollIntoView({ behavior: 'smooth' });
    }
  }, [qaList, isLoading]);

  const handleAsk = async (questionText) => {
    const textToSend = (questionText || input).trim();
    if (!textToSend || isLoading) return;

    if (textToSend.length > 1000) {
      setError('Question exceeds the 1,000 character limit.');
      return;
    }

    setError(null);
    setIsAuthError(false);
    setLastFailedQuestion(null);
    setInput('');
    setIsLoading(true);

    const questionEntry = {
      id: `qa-${Date.now()}`,
      question: textToSend,
      answer: null,
      sources: [],
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    };

    setQaList((prev) => [...prev, questionEntry]);

    try {
      const data = await chatService.askProductQuestion(productId, textToSend, conversationId);

      if (data.conversationId) {
        setConversationId(data.conversationId);
      }

      setQaList((prev) =>
        prev.map((item) =>
          item.id === questionEntry.id
            ? {
                ...item,
                answer: data.answer || data.reply,
                sources: data.sources || []
              }
            : item
        )
      );
    } catch (err) {
      console.error('Error asking product question:', err);
      const is401 = err.response?.status === 401;
      setIsAuthError(is401);
      const errMsg = is401
        ? 'Please sign in to ask questions about this product.'
        : (err.response?.data?.error || 'Unable to answer question right now. Please check your connection and retry.');
      setError(errMsg);
      setLastFailedQuestion(textToSend);

      // Remove the pending question placeholder on error
      setQaList((prev) => prev.filter((item) => item.id !== questionEntry.id));
    } finally {
      setIsLoading(false);
    }
  };

  const handleRetry = () => {
    if (lastFailedQuestion) {
      handleAsk(lastFailedQuestion);
    }
  };

  const handleClearThread = () => {
    setQaList([]);
    setConversationId(null);
    setError(null);
    setIsAuthError(false);
    setLastFailedQuestion(null);
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleAsk();
    }
  };

  return (
    <div
      className="product-qa-container"
      id="product-qa"
      style={{
        marginTop: '2.5rem',
        padding: '2rem',
        background: 'rgba(15, 23, 42, 0.55)',
        border: '1px solid var(--card-border, rgba(255, 255, 255, 0.08))',
        borderRadius: '16px',
        backdropFilter: 'blur(12px)',
        boxShadow: '0 8px 32px rgba(0, 0, 0, 0.25)'
      }}
    >
      {/* Section Header */}
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '1.25rem', flexWrap: 'wrap', gap: '0.75rem' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
          <div
            style={{
              width: '38px',
              height: '38px',
              borderRadius: '10px',
              background: 'linear-gradient(135deg, #4f46e5, #06b6d4)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              color: '#ffffff',
              boxShadow: '0 4px 12px rgba(79, 70, 229, 0.35)'
            }}
          >
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <path d="M12 2v4M12 18v4M4.93 4.93l2.83 2.83M16.24 16.24l2.83 2.83M2 12h4M18 12h4M4.93 19.07l2.83-2.83M16.24 7.76l2.83-2.83" />
            </svg>
          </div>
          <div>
            <h3 style={{ margin: 0, fontSize: '1.25rem', fontWeight: 700, color: '#ffffff', letterSpacing: '-0.02em' }}>
              Ask About This Product
            </h3>
            <p style={{ margin: 0, fontSize: '0.85rem', color: 'rgba(255, 255, 255, 0.6)' }}>
              Instant, verified answers about <strong style={{ color: '#06b6d4' }}>{product?.name || 'this product'}</strong>
            </p>
          </div>
        </div>

        {conversationId && (
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <span
              style={{
                fontSize: '0.75rem',
                padding: '0.35rem 0.75rem',
                background: 'rgba(16, 185, 129, 0.1)',
                border: '1px solid rgba(16, 185, 129, 0.25)',
                color: '#10b981',
                borderRadius: '20px',
                fontWeight: 600,
                display: 'inline-flex',
                alignItems: 'center',
                gap: '0.35rem'
              }}
            >
              <span style={{ width: '6px', height: '6px', borderRadius: '50%', background: '#10b981' }}></span>
              Follow-up Active
            </span>
            <button
              onClick={handleClearThread}
              style={{
                background: 'transparent',
                border: '1px solid rgba(255, 255, 255, 0.12)',
                color: 'rgba(255, 255, 255, 0.7)',
                padding: '0.35rem 0.75rem',
                borderRadius: '8px',
                fontSize: '0.75rem',
                cursor: 'pointer',
                fontWeight: 500,
                transition: 'all 0.2s'
              }}
              title="Start a new conversation thread"
            >
              New Question
            </button>
          </div>
        )}
      </div>

      {/* Suggested Prompt Chips */}
      {qaList.length === 0 && (
        <div style={{ marginBottom: '1.5rem' }}>
          <span style={{ fontSize: '0.8rem', color: 'rgba(255, 255, 255, 0.5)', display: 'block', marginBottom: '0.5rem', fontWeight: 500 }}>
            Suggested questions:
          </span>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.5rem' }}>
            {suggestedPrompts.map((promptText, idx) => (
              <button
                key={idx}
                onClick={() => handleAsk(promptText)}
                disabled={isLoading}
                style={{
                  background: 'rgba(255, 255, 255, 0.04)',
                  border: '1px solid rgba(255, 255, 255, 0.08)',
                  color: 'rgba(255, 255, 255, 0.85)',
                  padding: '0.5rem 0.9rem',
                  borderRadius: '20px',
                  fontSize: '0.82rem',
                  cursor: isLoading ? 'not-allowed' : 'pointer',
                  transition: 'all 0.2s',
                  textAlign: 'left'
                }}
                onMouseEnter={(e) => {
                  e.currentTarget.style.background = 'rgba(79, 70, 229, 0.15)';
                  e.currentTarget.style.borderColor = 'rgba(79, 70, 229, 0.4)';
                  e.currentTarget.style.color = '#ffffff';
                }}
                onMouseLeave={(e) => {
                  e.currentTarget.style.background = 'rgba(255, 255, 255, 0.04)';
                  e.currentTarget.style.borderColor = 'rgba(255, 255, 255, 0.08)';
                  e.currentTarget.style.color = 'rgba(255, 255, 255, 0.85)';
                }}
              >
                {promptText}
              </button>
            ))}
          </div>
        </div>
      )}

      {/* Q&A Conversation History Thread */}
      {qaList.length > 0 && (
        <div
          style={{
            display: 'flex',
            flexDirection: 'column',
            gap: '1.25rem',
            marginBottom: '1.5rem',
            maxHeight: '400px',
            overflowY: 'auto',
            paddingRight: '0.5rem'
          }}
        >
          {qaList.map((item) => (
            <div key={item.id} style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
              {/* Question Row */}
              <div
                style={{
                  alignSelf: 'flex-end',
                  maxWidth: '85%',
                  background: 'linear-gradient(135deg, #4f46e5, #4338ca)',
                  color: '#ffffff',
                  padding: '0.75rem 1rem',
                  borderRadius: '14px 14px 2px 14px',
                  fontSize: '0.9rem',
                  lineHeight: '1.45',
                  boxShadow: '0 4px 12px rgba(79, 70, 229, 0.25)'
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', gap: '1rem', marginBottom: '0.2rem' }}>
                  <span style={{ fontSize: '0.72rem', opacity: 0.85, fontWeight: 600 }}>You</span>
                  <span style={{ fontSize: '0.7rem', opacity: 0.7 }}>{item.timestamp}</span>
                </div>
                {item.question}
              </div>

              {/* Answer Card */}
              {item.answer ? (
                <div
                  style={{
                    alignSelf: 'flex-start',
                    maxWidth: '90%',
                    background: 'rgba(255, 255, 255, 0.04)',
                    border: '1px solid rgba(255, 255, 255, 0.09)',
                    color: 'rgba(255, 255, 255, 0.95)',
                    padding: '0.9rem 1.1rem',
                    borderRadius: '14px 14px 14px 2px',
                    fontSize: '0.9rem',
                    lineHeight: '1.55'
                  }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', marginBottom: '0.4rem' }}>
                    <span
                      style={{
                        fontSize: '0.72rem',
                        fontWeight: 700,
                        color: '#06b6d4',
                        background: 'rgba(6, 182, 212, 0.12)',
                        padding: '0.15rem 0.5rem',
                        borderRadius: '6px'
                      }}
                    >
                      ForgeAI Specialist
                    </span>
                  </div>
                  <div style={{ whiteSpace: 'pre-wrap' }}>{item.answer}</div>

                  {/* Grounding Sources Badge List */}
                  {item.sources && item.sources.length > 0 && (
                    <div style={{ marginTop: '0.75rem', paddingTop: '0.5rem', borderTop: '1px solid rgba(255, 255, 255, 0.06)', display: 'flex', flexWrap: 'wrap', gap: '0.4rem', alignItems: 'center' }}>
                      <span style={{ fontSize: '0.7rem', color: 'rgba(255, 255, 255, 0.45)', fontWeight: 600 }}>
                        Verified Sources:
                      </span>
                      {item.sources.map((src, i) => (
                        <span
                          key={i}
                          style={{
                            fontSize: '0.68rem',
                            color: 'rgba(255, 255, 255, 0.75)',
                            background: 'rgba(255, 255, 255, 0.06)',
                            padding: '0.15rem 0.45rem',
                            borderRadius: '4px'
                          }}
                        >
                          ✓ {src}
                        </span>
                      ))}
                    </div>
                  )}
                </div>
              ) : null}
            </div>
          ))}

          {/* Loading Indicator */}
          {isLoading && (
            <div
              style={{
                alignSelf: 'flex-start',
                background: 'rgba(255, 255, 255, 0.03)',
                border: '1px solid rgba(255, 255, 255, 0.06)',
                padding: '0.75rem 1rem',
                borderRadius: '12px',
                display: 'flex',
                alignItems: 'center',
                gap: '0.5rem',
                color: 'rgba(255, 255, 255, 0.7)',
                fontSize: '0.85rem'
              }}
            >
              <div
                style={{
                  width: '14px',
                  height: '14px',
                  border: '2px solid rgba(6, 182, 212, 0.25)',
                  borderTopColor: '#06b6d4',
                  borderRadius: '50%',
                  animation: 'spin 0.8s linear infinite'
                }}
              />
              <span>Consulting verified product knowledge...</span>
            </div>
          )}

          <div ref={qaBottomRef} />
        </div>
      )}

      {/* Error Banner with Sign In / Retry */}
      {error && (
        <div
          style={{
            background: isAuthError ? 'rgba(234, 179, 8, 0.1)' : 'rgba(239, 68, 68, 0.1)',
            border: isAuthError ? '1px solid rgba(234, 179, 8, 0.25)' : '1px solid rgba(239, 68, 68, 0.25)',
            color: isAuthError ? '#fde047' : '#fca5a5',
            padding: '0.75rem 1rem',
            borderRadius: '10px',
            marginBottom: '1rem',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: '0.75rem',
            fontSize: '0.85rem'
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <circle cx="12" cy="12" r="10" />
              <line x1="12" y1="8" x2="12" y2="12" />
              <line x1="12" y1="16" x2="12.01" y2="16" />
            </svg>
            <span>{error}</span>
          </div>
          <div style={{ display: 'flex', gap: '0.5rem', alignItems: 'center' }}>
            {isAuthError && onAuthTrigger && (
              <button
                onClick={onAuthTrigger}
                style={{
                  background: 'linear-gradient(135deg, #4f46e5, #06b6d4)',
                  border: 'none',
                  color: '#ffffff',
                  padding: '0.35rem 0.85rem',
                  borderRadius: '6px',
                  fontSize: '0.78rem',
                  fontWeight: 600,
                  cursor: 'pointer',
                  transition: 'all 0.2s'
                }}
              >
                Sign In
              </button>
            )}
            {lastFailedQuestion && (
              <button
                onClick={handleRetry}
                disabled={isLoading}
                style={{
                  background: isAuthError ? 'rgba(234, 179, 8, 0.2)' : 'rgba(239, 68, 68, 0.2)',
                  border: isAuthError ? '1px solid rgba(234, 179, 8, 0.4)' : '1px solid rgba(239, 68, 68, 0.4)',
                  color: '#ffffff',
                  padding: '0.35rem 0.75rem',
                  borderRadius: '6px',
                  fontSize: '0.78rem',
                  fontWeight: 600,
                  cursor: 'pointer',
                  transition: 'all 0.2s'
                }}
              >
                Retry
              </button>
            )}
          </div>
        </div>
      )}

      {/* Input Row */}
      <div style={{ display: 'flex', gap: '0.75rem', alignItems: 'center' }}>
        <input
          ref={inputRef}
          type="text"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          onKeyDown={handleKeyDown}
          placeholder={`Ask anything about ${product?.name || 'this product'} (e.g. materials, dimensions, stock)...`}
          disabled={isLoading}
          maxLength={1000}
          style={{
            flex: 1,
            background: 'rgba(255, 255, 255, 0.05)',
            border: '1px solid rgba(255, 255, 255, 0.12)',
            borderRadius: '10px',
            padding: '0.8rem 1rem',
            color: '#ffffff',
            fontSize: '0.9rem',
            outline: 'none',
            transition: 'border-color 0.2s'
          }}
          onFocus={(e) => (e.target.style.borderColor = '#6366f1')}
          onBlur={(e) => (e.target.style.borderColor = 'rgba(255, 255, 255, 0.12)')}
        />
        <button
          onClick={() => handleAsk()}
          disabled={isLoading || !input.trim()}
          style={{
            background: isLoading || !input.trim() ? 'rgba(79, 70, 229, 0.35)' : 'linear-gradient(135deg, #4f46e5, #06b6d4)',
            border: 'none',
            color: '#ffffff',
            padding: '0.8rem 1.4rem',
            borderRadius: '10px',
            fontSize: '0.9rem',
            fontWeight: 600,
            cursor: isLoading || !input.trim() ? 'not-allowed' : 'pointer',
            display: 'flex',
            alignItems: 'center',
            gap: '0.5rem',
            transition: 'all 0.2s',
            boxShadow: isLoading || !input.trim() ? 'none' : '0 4px 14px rgba(79, 70, 229, 0.4)'
          }}
        >
          {isLoading ? (
            'Asking...'
          ) : (
            <>
              <span>Ask</span>
              <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
                <line x1="22" y1="2" x2="11" y2="13" />
                <polygon points="22 2 15 22 11 13 2 9 22 2" />
              </svg>
            </>
          )}
        </button>
      </div>
      {input.length > 800 && (
        <span style={{ fontSize: '0.72rem', color: 'rgba(255, 255, 255, 0.5)', marginTop: '0.3rem', display: 'block' }}>
          {input.length}/1000 characters
        </span>
      )}
    </div>
  );
}
