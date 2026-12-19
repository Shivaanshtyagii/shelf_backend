# Messaging and ratings

Shelf's public API authenticates users and enforces listing visibility and ownership. The internal HTTP services trust only the gateway. Messaging serves participant-scoped inboxes, threads, and sends. Ratings addresses subjects by resource type and UUID at `/v1/ratings/subjects/{kind}/{subject}` and exposes review upserts, distributions, and uploader aggregates. Other authenticated Shelf features can reuse both contracts.

Build the API jar with `mvn package`. Run each service as a separate supervised process using the same migrated PostgreSQL database. Give the gateway and both processes the same randomly generated `SHELF_COMMUNITY_SECRET` via their secret environment. The services use the existing `SHELF_DB_URL`, `SHELF_DB_USER`, and `SHELF_DB_PASSWORD`. Run Flyway on the main API before accepting traffic.

```sh
java -Dloader.main=com.shelf.community.CommunityProcess -cp target/shelf-api-0.1.0-SNAPSHOT.jar org.springframework.boot.loader.launch.PropertiesLauncher --shelf.service=messaging --server.address=127.0.0.1 --server.port=8181 --spring.flyway.enabled=false
```

```sh
java -Dloader.main=com.shelf.community.CommunityProcess -cp target/shelf-api-0.1.0-SNAPSHOT.jar org.springframework.boot.loader.launch.PropertiesLauncher --shelf.service=ratings --server.address=127.0.0.1 --server.port=8182 --spring.flyway.enabled=false
```

Set `SHELF_MESSAGING_URL=http://127.0.0.1:8181` and `SHELF_RATINGS_URL=http://127.0.0.1:8182` on the gateway, then restart it. Keep both listeners private and use TLS for cross-host traffic. Each unset URL selects the corresponding in-process implementation for existing installations. For a new resource type, the calling gateway must authorize access to that subject before forwarding the authenticated viewer ID. Both modes read and write the same records. The frontend uses the existing authenticated Shelf endpoints in either mode.
