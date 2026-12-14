import axios from 'axios';

const API_URL = import.meta.env.VITE_API_URL || 'http://localhost:8080';

const getHeaders = () => {
  const token = localStorage.getItem('token');
  return {
    'Content-Type': 'application/json',
    ...(token ? { Authorization: `Bearer ${token}` } : {})
  };
};

export const chatService = {
  /**
   * Send a message to the ForgeAI chatbot endpoint.
   * @param {string} message - User message text
   * @param {string|null} conversationId - Optional session ID
   * @param {number|null} productId - Optional active product context ID
   * @param {string|null} requestId - Optional idempotency key
   * @returns {Promise<{reply: string, conversationId: string, action?: object, cartCount?: number, cartUpdated?: boolean, requiresAuth?: boolean, suggestedProducts?: array}>}
   */
  sendMessage: async (message, conversationId = null, productId = null, requestId = null) => {
    const payload = { message };
    if (conversationId) {
      payload.conversationId = conversationId;
    }
    if (productId) {
      payload.productId = productId;
    }
    if (requestId) {
      payload.requestId = requestId;
    }

    const response = await axios.post(
      `${API_URL}/api/chat`,
      payload,
      { headers: getHeaders() }
    );
    return response.data;
  },

  /**
   * Send a product-specific question to the ForgeAI Product Q&A endpoint.
   * @param {number|string} productId - Target product ID
   * @param {string} question - User question text
   * @param {string|null} conversationId - Optional session ID for follow-ups
   * @returns {Promise<{productId: number, productName: string, answer: string, reply: string, conversationId: string, sources: string[]}>}
   */
  askProductQuestion: async (productId, question, conversationId = null) => {
    const payload = { question, productId };
    if (conversationId) {
      payload.conversationId = conversationId;
    }

    const response = await axios.post(
      `${API_URL}/api/products/${productId}/qa`,
      payload,
      { headers: getHeaders() }
    );
    return response.data;
  }
};
