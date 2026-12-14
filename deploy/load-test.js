import http from 'k6/http';
import { check, sleep } from 'k6';

/**
 * AgriMax Backend 100-Concurrent-User Load Test (k6)
 *
 * Usage:
 *   k6 run -e BASE_URL=https://api.yourdomain.com deploy/load-test.js
 *
 * Optional authenticated endpoints check:
 *   k6 run -e BASE_URL=https://api.yourdomain.com -e AUTH_TOKEN="<jwt>" deploy/load-test.js
 */
export const options = {
  stages: [
    { duration: '15s', target: 50 },
    { duration: '15s', target: 100 },
    { duration: '60s', target: 100 },
    { duration: '10s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.01'],     // < 1% HTTP errors
    http_req_duration: ['p(95)<1000'],  // p95 < 1000ms
    checks: ['rate>0.99'],              // > 99% assertion pass rate
  },
};

const BASE_URL = (__ENV.BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const AUTH_TOKEN = __ENV.AUTH_TOKEN || '';

export default function () {
  // 1. Actuator health endpoint (unthrottled)
  const healthRes = http.get(`${BASE_URL}/actuator/health`, {
    tags: { endpoint: 'health' },
  });
  check(healthRes, {
    'health status is 200': (r) => r.status === 200,
    'health body is UP': (r) => {
      try {
        return r.json('status') === 'UP';
      } catch (_) {
        return false;
      }
    },
  });

  // 2. Public read-only catalog endpoint (DB read path)
  const cropsRes = http.get(`${BASE_URL}/api/v1/crops/public/list`, {
    tags: { endpoint: 'crops_list' },
  });
  check(cropsRes, {
    'crops status is 200': (r) => r.status === 200,
    'crops success is true': (r) => {
      try {
        return r.json('success') === true;
      } catch (_) {
        return false;
      }
    },
  });

  // 3. Optional authenticated paginated read check
  if (AUTH_TOKEN) {
    const headers = { Authorization: `Bearer ${AUTH_TOKEN}` };
    const postsRes = http.get(`${BASE_URL}/api/v1/marketplace/posts?page=0&size=20`, {
      headers,
      tags: { endpoint: 'marketplace_posts' },
    });
    check(postsRes, {
      'posts status is 200': (r) => r.status === 200,
      'posts success is true': (r) => {
        try {
          return r.json('success') === true;
        } catch (_) {
          return false;
        }
      },
    });
  }

  // Think time: 0.5s - 1.5s between user iterations
  sleep(0.5 + Math.random());
}
