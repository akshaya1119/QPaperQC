import axios from 'axios';

// Deliberately a separate axios instance from the tenant-user apiClient: platform admin
// sessions use a different JWT (no tenant_id) stored under a different localStorage key,
// and must never be conflated with a tenant user's token on outgoing requests.
const platformClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080',
});

platformClient.interceptors.request.use((config) => {
  const token = localStorage.getItem('platform-jwt');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export default platformClient;
