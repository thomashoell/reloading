# reloading - digital reloading logbook

[![Release](https://github.com/thomashoell/reloading/actions/workflows/release.yml/badge.svg?branch=main)](https://github.com/thomashoell/reloading/actions/workflows/release.yml)

*reloading* is a digital logbook for handloading ammunition: components and their lots, rifles, case preparation step by step, loads, cartridge batches and measured velocities, with printable slips for case and cartridge batches.

## Running

The application needs a PostgreSQL database (version 18 or newer) and an OpenID Connect provider for the login; it is made for Keycloak.

### Docker

Multi-arch images (`linux/amd64`, `linux/arm64`) are published to GHCR:

```
docker run -p 8080:8080 \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://<host>:5432/reloading \
  -e SPRING_DATASOURCE_USERNAME=<user> -e SPRING_DATASOURCE_PASSWORD=<password> \
  -e SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_KEYCLOAK_ISSUER_URI=https://<keycloak>/realms/<realm> \
  -e SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_KEYCLOAK_CLIENT_ID=<client id> \
  -e SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_KEYCLOAK_CLIENT_SECRET=<client secret> \
  ghcr.io/thomashoell/reloading:latest
```

Tags: `x.y.z`, `x.y`, `x` and `latest`. The image is based on `distroless/java25` and runs as the non-root user `65532`; it only writes to `/tmp`, so the root filesystem can be read-only. Behind a reverse proxy set `SERVER_FORWARD_HEADERS_STRATEGY=framework`, so the redirect URI of the login is built from the forwarded host.

Port 8080 is the application and requires a login. Port 8081 serves `/actuator/health` and `/actuator/prometheus` **without** login: publish it to your monitoring only, never to the outside.

Jar and image have [build provenance attestations](https://docs.github.com/en/actions/security-for-github-actions/using-artifact-attestations), the image is also signed keyless with [Sigstore](https://www.sigstore.dev/):

```
gh attestation verify oci://ghcr.io/thomashoell/reloading:<version> --owner thomashoell
```

### Kubernetes

A Helm chart is in [thomashoell/helm-charts](https://github.com/thomashoell/helm-charts/tree/main/charts/reloading):

```
helm install reloading oci://ghcr.io/thomashoell/charts/reloading --version <version> -f values.yaml
```

## Development

Requirements: Java 25, Docker (the tests start PostgreSQL 18 with Testcontainers).

CI lints the workflows ([actionlint](https://github.com/rhysd/actionlint)) and the Dockerfile ([hadolint](https://github.com/hadolint/hadolint)), builds the image and starts it once against a PostgreSQL container. To run the linters before each commit, install [pre-commit](https://pre-commit.com) and enable the hooks once per clone: `pre-commit install`.

```
./mvnw verify
```

To run the application, a PostgreSQL 18 database `reloading` (user and password `reloading`) is expected on `localhost:5432`, see [application.yaml](src/main/resources/application.yaml). The schema is created by Liquibase on startup.

Without login, for local development only (every request runs as the user `developer`, the application only listens on `localhost`):

```
./mvnw spring-boot:run -Dspring-boot.run.profiles=noauth
```

By default the application requires an OAuth2/OIDC login (e.g. Keycloak; redirect URI `<base URL>/login/oauth2/code/keycloak`) and doesn't start without these environment variables:

```
SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_KEYCLOAK_ISSUER_URI=https://<keycloak>/realms/<realm>
SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_KEYCLOAK_CLIENT_ID=<client id>
SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_KEYCLOAK_CLIENT_SECRET=<client secret>
```

## Data model

Components are split into a product and its purchased lots (`casing`/`casing_lot`, `bullet`/`bullet_lot`, `powder`/`powder_lot`, `primer`/`primer_lot`). A `processed_case` is a batch of cases of one lot that are prepared the same way, with the working steps done so far. A `load` is a recipe (case, bullet, powder, primer, charge, lengths), a `cartridge_batch` the cartridges loaded with it from one case batch and one lot of each component, and a `velocity_series` the velocities measured for a cartridge batch, shot by shot.

Cases of fired factory ammunition don't need a casing of the master data: their `casing_lot` can name the manufacturer of the ammunition, its caliber and optionally what the ammunition is called (e.g. "HIT Short Rifle") instead. Loads and ladders made of such cases have no `casing`; what the cases are follows from their case batch and its lot.

Fired cases are collected into a new `processed_case`, from one cartridge batch, several, or all of a load. `processed_case_source` links case batches and the cartridge batches their cases come from, many to many (e.g. different loads shot from the same rifle end up in one case batch); links can be added and removed later from either page. Cases, the rifle they were fired from and the cartridges they come from must be of the same caliber.

A `lands_measurement` is where the ogive of a bullet touches the lands of a rifle, measured on a dummy cartridge (bullet lightly pushed into the neck with thread locker, chambered, taken out once set): CBTO and optionally COAL at the lands, plus case length, base to shoulder and bullet length of the dummy. Loads and ladder steps of the rifle and bullet are checked against the latest measurement (preferably one with the same cases): closer than its minimum jump (default 1.2 mm, for monolithic copper bullets) they get a warning, by CBTO or, without one, by COAL.

Deleted user data goes to the trash of its owner first (`/trash`): rifles, dies, die parts, seating stems, lots, case batches, loads, ladders, cartridge batches, velocity series and lands measurements. Their rows live in `<table>_all` with a `deleted_at`; `<table>` is a view of the rows that are not deleted, so the application never sees the trash unless it asks `TrashService`. What a row takes with it when it is deleted (`ON DELETE CASCADE`, e.g. the steps of a ladder) goes to the trash and comes back with it; what something else still uses can't be deleted. The trash is emptied of what was deleted 30 days ago every night. **Schema changes of these tables go to `<table>_all`, and the view is created anew with the new columns** (see `098-trash.yaml`).

All measures are stored in SI base units: lengths in m, masses in kg, velocities in m/s, temperatures in K. The user interface converts to and from the units each user picks in the settings (weights in grains or grams, lengths in millimeters or inches).

## Users and permissions

The identity provider supplies the identity and the role. Users live in the application (`app_user`, keyed by the OIDC subject) and are created on the first request after the first login. The role is not stored: it is read at every login from the client roles of the client the application logs in with (claim `resource_access.<client id>.roles`).

| Client role | May |
|---|---|
| `viewer` (also: no role) | read the data of every user |
| `editor` | also create data and change their own |
| `admin` | also change the data of others |

In Keycloak, client roles are only added to the access token by default. Switch on *Add to ID token* (or *Add to userinfo*) for the mapper `client roles` of the client scope `roles`, otherwise everybody is a viewer. A changed role takes effect with the next login.

- Master data (manufacturers, calibers and the component products `casing`, `bullet`, `powder`, `primer`) is visible to everybody and immutable: the application only reads it. Rows come from Liquibase changesets (`src/main/resources/db/changelog/changes/1xx-seed-*.yaml`), so a missing entry is added with a new changeset and a new version. Released changesets are never edited.
- User data (rifles, lots, case batches, loads, cartridge batches, velocity series) belongs to the user who created it (`owner`). Everybody can read it; lists show the own data unless everybody's is asked for. Composite foreign keys make sure that user data only references user data of the same owner, whoever changes it.

With the profile `noauth` every request runs as the fixed user `developer`, who may do everything.

## Sighting-in targets

Under "Anschussscheibe" a user makes a target to print on A4: a grid in the clicks of the scope (1/10 MIL or 1/4 MOA) for a distance of 100 to 1000 m, with a diamond to aim at. One cell is one click at that distance. At 100 m there are two more small targets and the line 4 cm high (GEE); beyond, only the target in the middle, grown as far as the sheet takes it, and dashed lines that keep the width of a click at 100 m. Rifle, caliber and the code of the cartridges can be taken from a cartridge batch or a rifle. For a ladder the sheet has one small target per step, as many per sheet as fit. Nothing is stored. Print without scaling; the sheet carries a 50 mm rule to check.

## MCP endpoint

With `RELOADING_MCP_ENABLED=true` the application serves an [MCP](https://modelcontextprotocol.io) endpoint at `/mcp` (Streamable HTTP, stateless, JSON answers), through which an assistant such as Claude reads the data of the user who authorized it. It is **read only**, and unlike the pages it only returns the user's own data. All figures say their unit in the field name (grains, mm, m/s).

Tools: `list_rifles`, `list_lots`, `list_case_batches`, `list_loads`, `get_load`, `list_cartridge_batches`, `list_velocity_series`, `get_velocity_series`, `list_ladders`, `get_ladder`, `list_lands_measurements`, `find_by_code`; where tricklers are allowed (see "Trickler") also `list_tricklers`, `get_trickler_state` and `get_trickler_profile`, which read from the user's device and change nothing on it.

| Variable | Meaning |
| --- | --- |
| `RELOADING_MCP_ENABLED` | `true` switches the endpoint on (default off: then there is no `/mcp`) |
| `RELOADING_MCP_RESOURCE` | public address of the endpoint, e.g. `https://ladebuch.example.org/mcp`; required |
| `RELOADING_MCP_AUDIENCE` | audience a token must have; default: the resource |
| `RELOADING_MCP_SCOPE` | scope a token must have; default `reloading.read` |
| `RELOADING_MCP_ISSUER` | issuer of the tokens; default: the identity provider of the login |

Authorization follows the MCP specification (OAuth 2.1): the endpoint is a resource server. Without a token it answers `401` with `WWW-Authenticate: Bearer resource_metadata="…/.well-known/oauth-protected-resource/mcp"`; that document (RFC 9728) names the identity provider, where the client sends the user to log in. A token is accepted if it is signed by the issuer, not expired, has the audience and the scope. The user is the `sub` of the token, the same as with the login. There are no sessions or cookies on this path.

What the identity provider (Keycloak) needs:

- a client scope `reloading.read` with an audience mapper that adds the resource (`https://ladebuch.example.org/mcp`) to `aud` of the access token, and, if roles matter later, the client roles of the application;
- a client for each MCP client (public, authorization code with PKCE, its redirect URI, the scope `reloading.read` as optional scope), or dynamic client registration restricted to the hosts of the clients you trust.

What the ingress needs: route only `/mcp` and `/.well-known/oauth-protected-resource` to port 8080 in addition to what is public already, with a rate limit. The management port stays inside.

## Trickler

A user can add their own powder trickler ([Robo-Trickler](https://github.com/ripper121/RoboTrickler), firmware 2.14 and 2.15) under "Trickler" and send it the powder charge of a load, also of a ladder step. The application sets the profile and the target and shows weight and state; it can stop the trickler but **never starts it**: that is done at the device.

| Variable | Meaning |
| --- | --- |
| `RELOADING_TRICKLER_ALLOWED_HOSTS` | host names a trickler may have, comma separated, each written out (no patterns). Default empty: the feature is off |

The server calls the address a user enters, from inside its network. So only names the operator lists are called, only `http(s)://host[:port]` without path is taken, redirects are not followed and only the fixed paths of the device are requested. The host that is called is the name from the list, not the text the user typed.

What to know about the device:

- It has no login. Whoever reaches it in the network can operate it; keep it in a network only the application and you reach.
- Target and weight are in the unit the scale is set to. A firmware that reports it (`unit` in `/getTricklerState`) is sent the charge in that unit, grains or grams; with any other unit, or none, the application sends nothing. A firmware without the field is sent grains, so its scale must be set to grains.
- Up to firmware 2.14 it answers "Value set." also when it did not take a value. The application reads profile and target back and reports a mismatch.
- Profiles are kept on the device. Per trickler the application stores which one to use and selects it before it sends a target.

A trickler is visible to its owner only, also for administrators. The MCP endpoint lets the owner's assistant read its state and its profiles; it can't set, start or stop anything.

## Contributing

Changes go through pull requests against `main`, which are squash-merged. The PR title must be a [Conventional Commit](https://www.conventionalcommits.org/) (e.g. `feat: add primer entity`); it becomes the commit message and decides the next version.

## Releases

Every merge to `main` runs the [release workflow](.github/workflows/release.yml): after the full CI pipeline, [semantic-release](https://github.com/semantic-release/semantic-release) derives the version from the Conventional Commits since the last tag, updates [CHANGELOG.md](CHANGELOG.md), pushes the release commit and tag (no `v` prefix) and creates the GitHub release with the jar attached. Then the image is pushed to GHCR, and [thomashoell/helm-charts](https://github.com/thomashoell/helm-charts) is told to open the PR that updates the chart.

- `fix:`, `perf:`, `build(deps):` → patch; `feat:` → minor; `feat!:` / `BREAKING CHANGE:` footer in the PR description → major; `docs`, `ci`, `chore`, `refactor`, `test` → no release.
- Don't edit CHANGELOG.md or create tags by hand.
- The release commit is pushed by the GitHub App `thomashoell-release-bot`, the only actor allowed to bypass the `main` ruleset.
