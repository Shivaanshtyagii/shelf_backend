
## Shelf development cost controls

Keep development within existing free plans. Before enabling a paid API, upgrading a plan, raising quotas or adding a recurring service, document its idle and peak usage, cap, failure behavior and rollback. Get owner approval for spend. Keep secrets out of logs, commits, screenshots and client bundles. Never connect tests to a hosted database.

- Use local Postgres for routine testing. Neon main and dev share 100 CU-hours. At 0.25 CU the entire project has 400 active branch-hours/month. Budget 10 combined hours/day or less. Check counters through the control plane without waking SQL. Investigate above 3 CU-hours/day or 70 CU-hours/month.
- Check liveness with /api/health without cookies or auth. Never schedule Explore, login, DB pings or synthetic traffic. Use after-commit events and bounded retries. Align recovery jobs every six hours. Disable JDBC sessions for stateless processes, pool minimum idle and keepalive must be zero.
- For any new polling, stop on hidden/offline/idle, back off on errors and cancel on unmount. Keep Places and Gemini opt-in. Preserve manual address and email paths. Keep private files and auth out of shared caches.
- R2 Standard is shared across buckets. Keep tracked bytes below 4 GB per environment and check actual account totals including staging and multipart. Investigate at 7 GB, 700k A writes or 7M B reads. Resend target under 80/day and 2400/month. Do not treat alerts as spending caps.
- Before release test upload completion, retries, and auth. After deploy leave tabs closed for 10 minutes outside maintenance, check Neon becomes idle and counters flatten. Investigate any repeated SQL, crash retries or unexpected origin traffic. Do not log raw URLs, tokens, credentials or request bodies.
