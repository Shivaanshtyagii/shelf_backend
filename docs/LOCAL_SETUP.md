# Local setup

Run commands from the root of this repository unless a command changes directories. Install JDK 21 and Maven, then confirm that Maven is using the intended JDK.

```sh
java -version
mvn -version
```

## Start with Neon Auth

1. Install Node.js 22+ and the Neon CLI. Check `node --version` and `neon --version`. Run `neon login` if the CLI needs authentication.
2. Install the helper dependencies. A fresh clone needs a link to the team's existing development branch. Replace the project ID below with the team's project ID. For an existing checkout with a linked branch, proceed to the environment pull.

   ```sh
   cd tooling/neon
   npm ci
   neon link --project-id YOUR_PROJECT_ID --branch dev
   neon env pull --services postgres,auth
   npm run dev:neon
   ```

3. In a separate terminal, run `curl -i http://localhost:8080/api/health`. Flyway must finish before the API serves requests. In the Shelf client, sign in and open a protected page. A direct unauthenticated request to `/api/auth/me` returns 401.

The CLI stores its ignored branch link in `tooling/neon/.neon`. The launcher reads `.env` or `.env.local` there, with a fallback to the existing root env file. Shell variables take precedence. It starts Maven at the repository root, converts the pooled and direct Neon URLs to TLS-verified JDBC connections, and passes the Auth settings to Spring. To start again from the root, use `npm --prefix tooling/neon run dev:neon`.

Managed email, verification and Google login are configured in Neon Auth. The client uses the same branch's Auth URL and forwards its access token to Spring. A 401 suggests checking the token, issuer and audience. A 403 after login can indicate an email, moderator, or campus verification requirement. The response detail and request ID identify the failing step.

## Start with native PostgreSQL

1. Provision a development database and user, for example with PostgreSQL's `createuser --pwprompt shelf` and `createdb --owner=shelf shelf` as a local administrator. The migration user needs permission to create schemas and the `pg_trgm` extension.
2. Export settings in your shell. Replace the example password with the one you chose.

   ```sh
   export SPRING_PROFILES_ACTIVE=local
   export SHELF_DB_URL='jdbc:postgresql://localhost:5432/shelf'
   export SHELF_DB_USER=shelf
   export SHELF_DB_PASSWORD='your-local-password'
   mvn spring-boot:run
   ```

3. Check `/api/health` and `/api/explore`. The local profile enables SQL statement logging and credentialed CORS for the configured `SHELF_WEB_ORIGIN`. It permits session cookies on local HTTP.

For Spring-managed email, configure the `SHELF_SMTP_*` variables, sender and public web origin before requesting verification or reset links. For legacy Google OAuth, set `SHELF_AUTH_GOOGLE_CLIENT_ID`, `SHELF_AUTH_GOOGLE_CLIENT_SECRET` and `SPRING_PROFILES_ACTIVE=local,google`. Register the exact web origin followed by `/api/login/oauth2/code/google` as the OAuth redirect URI. A moderator may approve sellers, listings, directory entries, and affiliation requests. To grant that role, an authorized operator can update `accounts.member.role` for the verified member's unique `neon_subject`.

## Run the tests

```sh
mvn test
```

With a running Docker-compatible runtime, Testcontainers starts PostgreSQL 17 for the suite and cleans it up afterward. This is the CI path. To use native PostgreSQL, create a separate disposable database with the same extension privileges and export its test credentials. The HTTP tests insert fixtures and run all migrations.

```sh
export SHELF_TEST_DB_URL='jdbc:postgresql://localhost:5432/shelf_test'
export SHELF_TEST_DB_USER=shelf_test
export SHELF_TEST_DB_PASSWORD='your-test-password'
mvn test
```

## Deploy the API

Build with `mvn package`. For managed auth, run the jar with `SPRING_PROFILES_ACTIVE=neon,prod`, the public HTTPS `SHELF_WEB_ORIGIN`, pooled `SHELF_DB_*` credentials, direct `SHELF_DB_DIRECT_*` migration credentials, and the branch's HTTPS `SHELF_AUTH_BASE_URL` and `SHELF_AUTH_JWKS_URL`. Budget the per-instance `SHELF_DB_POOL_MAX` across all replicas. The production profile enables secure cookies and structured logs. The Node helper is for development.

Enable cloud uploads only after configuring a private R2 bucket, scoped credentials, quotas, and a reachable ClamAV scanner that accepts the full direct-upload PDF limit. Marketplace photos are re-encoded and authorized downloads receive short-lived links. Digital checkout, refunds, and payouts stay disabled. See the [environment reference](../.env.example) for the complete list of settings.

### Direct document uploads

Web and mobile clients use the same authenticated JSON API. Session clients send the existing CSRF header on POSTs. Check the capabilities endpoint before enabling uploads.

1. Send `POST /api/documents` with a manifest such as `{"type":"PDF","files":[{"mimeType":"application/pdf","sizeBytes":123456}]}`. For `SCANNED_IMAGES`, supply one file per page in reading order. Each file can include a lowercase hex `sha256Checksum`. The response includes the document ID, which also serves as the listing asset ID.
2. For each file, send `POST /api/documents/{id}/uploads/{number}/urls` (numbering starts at 1). Upload each target's exact byte slice to its signed URL using PUT. For a single target with `multipart:false`, send the declared Content-Type. For multipart targets, retain the ETag returned for each part, including its quotes. Use a Blob slice in browsers so the HTTP stack supplies the correct Content-Length. Request fresh URLs for the same file to resume an expired plan.
3. Send `POST /api/documents/{id}/uploads/{number}/complete` with `{"etags":[]}` for a single PUT or the part ETags in part-number order for multipart. Completion can be retried. The final verified input queues processing automatically.
4. Poll `GET /api/documents/{id}` with backoff until READY or FAILED. READY includes `originalUrl`, `thumbnailUrl`, `previewUrl`, `pageCount` and `previewPageCount`. Scan batches also expose ordered original page URLs and an assembled PDF. Read URLs expire after two minutes. Fetch the document again to renew them. Use a READY document ID when attaching notes to a listing.

Direct uploads accept PDFs up to 256 MiB and 200 pages. PDFs above 8 MiB use 8 MiB parts. Scan batches accept up to 200 JPEG, PNG or WebP images, each up to 16 MiB and 50 megapixels, within the same 256 MiB batch limit. Owner and account quotas apply to both retained originals and generated artifacts. The compatibility multipart/form-data endpoint retains its 25 MB PDF limit.

Configure bucket CORS for the web origins that use the API, allowing PUT and GET, the Content-Type header, and exposing ETag. Limit bucket credentials to the backend. Configure an R2 lifecycle rule on the `incoming/` prefix to expire staging objects and abort incomplete multipart uploads after a few days as a fallback for interrupted storage calls. Configure ClamAV's StreamMaxLength, MaxFileSize, and MaxScanSize to cover the largest permitted document and its scan workload. Give the worker temporary disk space for the input, PDFBox scratch files and derived PDFs. Unclaimed uploads expire after 24 hours of inactivity. Listings retain their claimed documents. See the [R2 presigned URL and browser CORS guide](https://developers.cloudflare.com/r2/api/s3/presigned-urls/).

### College verification

The college email flow uses Shelf’s SMTP configuration. Set `SHELF_SMTP_HOST`, `SHELF_SMTP_PORT` and `SHELF_MAIL_FROM`, plus the SMTP credentials and TLS settings required by your provider. A six-digit code expires after ten minutes and allows five attempts. Shelf checks the primary email first and also accepts a college-issued secondary email. The most specific registered domain wins. An unmapped address ending in .ac.in, .edu.in, .res.in or .edu can claim its exact domain for the selected college on successful confirmation. Registry rows record the source. MAILBOX_OTP means the first student chose the college and proved control of the mailbox. A mistaken first claim can affect subsequent students. Personal mail providers are ineligible.

V22 seeds India-only [Hipo domains](https://github.com/Hipo/university-domains-list) by unambiguous normalized institution name joined to the bundled AISHE catalog. [VarthanV](https://github.com/VarthanV/Indian-Colleges-List) supplies additional names keyed by AISHE code. Affiliated colleges do not inherit the parent university’s domain from this dataset. The Delhi mapping also comes from the [UGC central university list in the annual report](https://www.ugc.gov.in/pdfnews/1120661_UGC-ANNUAL-REPORT-ENGLISH-2019-20.pdf#page=119). To prepare a future migration, run `python3 tooling/catalog/build_domain_seed.py world_universities_and_domains.json colleges.json` and review the resulting mappings before shipping.

Automated proof checks default off. After reviewing provider billing and data handling, set `SHELF_COLLEGE_VISION_ENABLED=true` and `SHELF_COLLEGE_VISION_KEY` in the backend and restart it. The verification screen reads availability from the backend. `SHELF_COLLEGE_VISION_MODEL` selects the Gemini model and defaults to `gemini-2.5-flash`. Shelf sends the ID to Gemini for this check and does not store the uploaded document. Use synthetic cards for tests on Google's unpaid services.

### Explicit content moderation

Set `SHELF_OPENAI_MODERATION_KEY` in the backend environment to enable the `omni-moderation-latest` scanner. Keep the key server-side. Without a key, new and edited publications and new profile photos stay in the moderator queue. Client results are hints only; the server independently scans uploaded content. The scanner runs after commit, uses the existing six-hour recovery window, limits each listing to 100 moderation requests, and stops incomplete scans in manual review. PDF visuals use deterministic samples of at most five pages. Existing approved listings retain their status until edited. Moderators can inspect and approve or reject pending or quarantined listings and photos in `/moderation`. The previous approved profile photo remains visible while its replacement is reviewed.
