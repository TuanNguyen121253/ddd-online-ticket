import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
    stages: [
        { duration: '15s', target: 50 },    // Stage 1: Warm-up (50 concurrent users)
        { duration: '20s', target: 200 },   // Stage 2: Moderate traffic (200 users)
        { duration: '30s', target: 500 },   // Stage 3: High traffic (500 users)
        { duration: '30s', target: 1000 },  // Stage 4: Peak stress (1,000 users)
        { duration: '15s', target: 0 },     // Stage 5: Cool-down
    ],
    thresholds: {
        http_req_failed: ['rate<0.01'],     // Fail test if error rate > 1%
        http_req_duration: ['p(95)<100'],   // Fail test if 95% of requests take > 100ms
    },
};

export default function () {
    const res = http.get('http://localhost:1122/ticket/1/detail/1');

    check(res, {
        'HTTP status is 200': (r) => r.status === 200,
    });

    // Short think-time between requests per user
    sleep(0.05);
}
