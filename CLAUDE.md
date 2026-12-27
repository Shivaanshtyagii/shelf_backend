@AGENTS.md

## ShelfHub repositories

This is the Java 21 Spring Boot API. Its siblings are `shelf_frontend` (website), `shelf_mobile` (Expo app) and `shelfhub-admin` (console, which shares this database). A branch or merge here does not update them. Installed mobile apps update later than the API, so keep responses backward compatible.

Read `docs/ARCHITECTURE.md` and `docs/LOCAL_SETUP.md` before changing code.

## Working in a cloud session

- Check with `mvn -B verify`. The tests need PostgreSQL and use Testcontainers when Docker is running, so try `service docker start` first. Otherwise start the installed PostgreSQL, create a disposable database, and set `SHELF_TEST_DB_URL`, `SHELF_TEST_DB_USER` and `SHELF_TEST_DB_PASSWORD` as `docs/LOCAL_SETUP.md` describes. Never point tests at a hosted database.
- Push a feature branch and open a pull request. **Merging to `main` deploys to the live API** and runs new Flyway migrations on the production database: CI publishes a JAR and the server installs it within minutes. The owner decides when to merge.
- A failed release rolls the code back, but applied migrations stay. Add only backward-compatible migrations and never edit an applied one.
- After a merge, confirm that CI succeeded and `https://shelfhub.in/api/shelf/health` responds.
