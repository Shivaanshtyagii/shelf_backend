# Shelf API

Shelf runs a campus notes and pickup marketplace as one Java 21 Spring Boot application. Each feature owns its endpoints, business rules, and PostgreSQL queries. Start in the feature that owns the route you are debugging. [Module and schema map](docs/ARCHITECTURE.md)

## Start the API

With Maven, Node.js 22+, and an existing Neon development-branch link, run these commands from the repository root.

```sh
npm --prefix tooling/neon ci
npm --prefix tooling/neon run dev:neon
```

In a second terminal, check the running process.

```sh
curl -i http://localhost:8080/api/health
```

Expect HTTP 200, an `X-Request-Id` header, and `{"status":"up"}`. First-time setup, native PostgreSQL, email, Google OAuth, and production environment settings are covered in the [local setup guide](docs/LOCAL_SETUP.md). Safe example values are in [.env.example](.env.example).

## Test and build

```sh
mvn test
mvn package
```

HTTP tests run Flyway and exercise a real PostgreSQL database, session cookies, and authorization. Testcontainers provisions PostgreSQL by default and requires a running Docker-compatible runtime. Developers using native PostgreSQL can supply a dedicated test database. The deployed application needs Java and PostgreSQL. [Test setup](docs/LOCAL_SETUP.md#run-the-tests)

## Repository map

| Path | Contents |
| --- | --- |
| [src/main/java/com/shelf/api](src/main/java/com/shelf/api) | Application entry point, eight feature modules, shared infrastructure |
| [src/main/resources](src/main/resources) | Spring profiles and versioned Flyway migrations |
| [src/test/java/com/shelf/api](src/test/java/com/shelf/api) | Module rules, feature tests, shared PostgreSQL and HTTP fixtures |
| [tooling/neon](tooling/neon) | Neon branch configuration and development launcher |
| [.github/workflows/ci.yml](.github/workflows/ci.yml) | Maven tests on pull requests and pushes to main |

### Owner-only admin panel (optional)

The panel is disabled unless the backend has `SHELF_OWNER_MEMBER_ID` set to
the immutable **ShelfHub member UUID** of the verified owner. Confirm that ID
from the owner's authenticated `/api/auth/me` response (or an authorized
read-only lookup). Do not use an email, display name, Neon subject, or a public
frontend env var. Only that UUID can use `/api/owner/*`, even if other accounts
are moderators. Leaving the setting unset disables all owner controls.

The owner can search users and listings, edit display names/handles or listing
titles/descriptions, and take down listings. Removing a member blocks their
ShelfHub sessions and future access under the same linked identity, removes
their public profile and personal profile fields, and takes down their
listings. It retains an anonymized member reference for other people's existing
chats, and does not delete the identity from Neon Auth. Listing takedown uses
the existing archive and attachment cleanup path; it is not an immediate hard
purge of the listing row. The panel cannot remove the configured owner. Owner
writes are recorded by actor, action, target and time without copying profile
fields or chat contents into the audit log.

Pair with the owner-panel frontend PR. Before rollout, test an owner, an ordinary
user, and a moderator on a nonproduction database. Verify that the owner link
is hidden for all other accounts, that direct API calls cannot access records,
and that a surviving test member can still read messages from a removed member.
