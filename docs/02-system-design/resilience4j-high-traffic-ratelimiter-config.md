# High Traffic Illustration: Resilience4j RateLimiter

> **Status (2026-12-26):** a learning experiment. The demo endpoints (`WelcomeController`) were removed, so **no endpoint uses this rate limiter now**. The configuration is still in `application.yml`; the results below were recorded before the removal.

## Tooling Note: Viewing `.md` Files in IntelliJ IDEA
If `.md` files open as plain text without the Markdown preview pane:
1. Open **Settings -> Editor -> File Types -> Markdown**.
2. Click **`+`** under *File name patterns*, add **`*.md`**, and click **Reassign** when prompted.

## Configuration (`../../ddd-start/src/main/resources/application.yml`)
- Configured `backendA`, `limitForPeriod: 3` and `limitRefreshPeriod: 10s` (max 3 requests per 10 seconds).
- Set `timeoutDuration: 0` so excess requests fail fast during traffic spikes.

![RateLimiter Configuration](images/resilience4j-high-traffic-ratelimiter-config.png)

## Verification Result
- First 3 requests succeed (`200 OK`).
- 4th request within 10 seconds is rejected immediately (`429 Too Many Requests` / `RequestNotPermitted`).

![RateLimiter Test Result](images/resilience4j-high-traffic-ratelimiter-429-test.png)
