const API_BASE = 'http://localhost:8080/api';
const TOKEN_KEY = 'facturestock_token';

export function getToken() {
  return localStorage.getItem(TOKEN_KEY);
}

export function setToken(token) {
  localStorage.setItem(TOKEN_KEY, token);
}

export function clearToken() {
  localStorage.removeItem(TOKEN_KEY);
}

async function request(path, { method = 'GET', body, isLogin = false } = {}) {
  const headers = {};
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  const token = getToken();
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }

  let response;
  try {
    response = await fetch(`${API_BASE}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (networkError) {
    throw new Error('Serveur indisponible, vérifiez que la plateforme est démarrée.');
  }

  if (response.status === 401 && !isLogin) {
    clearToken();
    window.location.assign('/login');
    throw new Error('Session expirée, veuillez vous reconnecter.');
  }

  if (response.status === 204) {
    return null;
  }

  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch (parseError) {
      data = null;
    }
  }

  if (!response.ok) {
    const error = new Error(data?.message || `Erreur HTTP ${response.status}`);
    error.status = response.status;
    error.errors = data?.errors || {};
    throw error;
  }
  return data;
}

export const api = {
  login: (username, password) =>
    request('/v1/auth/login', {
      method: 'POST',
      body: { username, password },
      isLogin: true,
    }),
  clients: {
    list: () => request('/v1/clients'),
    create: (client) => request('/v1/clients', { method: 'POST', body: client }),
    update: (id, client) => request(`/v1/clients/${id}`, { method: 'PUT', body: client }),
    remove: (id) => request(`/v1/clients/${id}`, { method: 'DELETE' }),
  },
  products: {
    list: () => request('/v1/products'),
    create: (product) => request('/v1/products', { method: 'POST', body: product }),
    update: (id, product) => request(`/v1/products/${id}`, { method: 'PUT', body: product }),
    remove: (id) => request(`/v1/products/${id}`, { method: 'DELETE' }),
    syncStock: () => request('/v1/products/sync-stock', { method: 'POST' }),
  },
  invoices: {
    list: () => request('/v1/invoices'),
    get: (id) => request(`/v1/invoices/${id}`),
    create: (invoice) => request('/v1/invoices', { method: 'POST', body: invoice }),
  },
};
