import http from 'k6/http';
import { check } from 'k6';

export const options = {
    scenarios: {
        auto_scale_rps: {
            executor: 'ramping-arrival-rate',
            startRate: 200,
            timeUnit: '1s',
            preAllocatedVUs: 200,
            maxVUs: 1500,
            stages: [
                { target: 200, duration: '15s' },   // Hold 200 RPS
                { target: 1000, duration: '30s' },  // Scale up to 1,000 RPS
                { target: 2500, duration: '30s' },  // Scale up to 2,500 RPS
                { target: 0, duration: '10s' },     // Ramp down
            ],
        },
    },
    thresholds: {
        http_req_failed: ['rate<0.01'],
        http_req_duration: ['p(95)<150'],
    },
};

export default function () {
    const res = http.get('http://localhost:1122/ticket/1/detail/1');
    check(res, { 'status is 200': (r) => r.status === 200 });
}
