import axios from 'axios';
import { EQUIPMENT_BUILD_SHA, EQUIPMENT_ENABLED } from '../equipment/featureGate';

const API_BASE = import.meta.env.VITE_API_BASE ?? '/api';

const client = axios.create({
  baseURL: API_BASE,
  headers: { 'Content-Type': 'application/json' },
  withCredentials: true,
});

client.interceptors.request.use((config) => {
  const auditActionId = (config as typeof config & { auditActionId?: string }).auditActionId;
  if (auditActionId) {
    config.headers.set('X-User-Action-Id', auditActionId);
  }
  // Mixed/stale builds are rejected by the backend equipment filter.
  if (EQUIPMENT_ENABLED && String(config.url ?? '').startsWith('/equipment-checks')) {
    config.headers.set('X-Equipment-Build-Sha', EQUIPMENT_BUILD_SHA);
  }
  return config;
});

client.interceptors.response.use(
  (res) => res,
  (err) => {
    if (err.response?.status === 401) {
      window.dispatchEvent(new CustomEvent('auth:unauthorized'));
    }
    return Promise.reject(err);
  }
);

export default client;
