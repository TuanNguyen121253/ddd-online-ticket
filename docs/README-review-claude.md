# README merge review

> Historical reference. Use the [current documentation index](README.md) for current paths, feature status and contributor guidance.

Review notes from the original index merge.

## A. Fixed in the merged README

| #   | Gemini's version | Why it was wrong or weak | Now |
| --- | --- | --- | --- |
| 1   | 10,000 to 12,000 RPS | One of three 12,000 runs collapsed | 10,000 RPS; 12,000 unstable |
| 2   | p50 0.52 to 0.95 ms | 0.52 ms came from 8,000 RPS | p50 0.62 ms, p99 110 ms at 10,000 |
| 3   | 2,000 RPS MySQL ceiling | 2,000 passed; the limit is between 2,000 and 4,000 | "Passed 2,000, collapsed at 4,000" |
| 4   | Tag `v1.0-redis-l2-cache` | Not valid SemVer | `v1.0.0`, description goes in the tag message |
| 5   | New files "planned", no links | They were delivered as drafts | Linked and marked Draft |
| 6   | ADR 001 "planned", with new rationale | Your original index listed it as a file | Linked, original description |
| 7   | One status for documents and features | A written design does not prove built code | Two separate statuses |
| 8   | Resilience4j listed as between processes | It is a library inside the JVM | Question 6 asks about runtime behavior |
| 9   | Raw benchmark output location | Earlier draft paths differed from the wrapper | Current runs use `performance-tests/vegeta/reports/` |
| 10  | "Maven" in the tree | No build tool has been shown to me | "rules and commands" |
| 11  | No roadmap, though `00-product` promises one | Broken promise | `00-product/roadmap.md` added |
| 12  | No reading order | Newcomers and agents must guess | "Start here" table |

A correction to my last reply: k6 is listed in your original index, so only the presence of k6 scripts needs checking.

## B. Still to verify (find them with `grep -n VERIFY docs/README.md`)

| Marker | Check | How |
| --- | --- | --- |
| VERIFY 1 | Which tag exists | `git tag -l -n` |
| VERIFY 2 | p99 is really 110 ms (result rows had 4 latency columns under 3 names) | Open a `.txt` report for a 10,000 RPS run |
| VERIFY 3 | L1, Redisson lock and Resilience4j are in the code | `grep -rnE "Caffeine\\|CacheBuilder\\|RLock\\|@CircuitBreaker\\|@RateLimiter" --include=*.java .` then check they are on the request path |
| VERIFY 4 | Draft values match the system | Fill in or confirm each draft |
| VERIFY 5 | ADR 001 exists | `ls docs/03-adr` |
| VERIFY 6 | The v1.0 report does not repeat the 10,000 to 12,000 claim | Read its verdict and numbers |
| VERIFY 7 | Runbooks were moved to `07-runbooks/` | `ls docs/07-runbooks` |

Remove each marker once checked.

## C. Before committing

- Draft files and `AGENTS.md` come from the earlier zip. If you did not unzip it, do that first.
- If ADR 001 or another "Exists" file is missing, mark it "To write" and remove its link.
- Add `results/**/*.bin` to `.gitignore`.

## D. Later

- Run a link check in CI.
- Fill in the build, test and run commands in `AGENTS.md`.