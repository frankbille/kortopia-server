# Kortopia server

The home of cards, prices, pictures, users and portfolios for [Kortopia](https://github.com/frankbille/kortopia), an app for collectors of physical trading cards.
The app works offline and has its own copy of everything; the server keeps the devices in step and the portfolios safe.

**This is only code.** It holds no cards, prices or pictures. Another program delivers those through the API, and they belong to others: by default
they can only be read by somebody who is signed in.

- [docs/API.md](docs/API.md): how to deliver cards, prices and pictures, and how the app syncs, with examples. The contract is [api/openapi.yaml](api/openapi.yaml).
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): how it is built, how to test it, and known pitfalls.
- [docs/DECISIONS.md](docs/DECISIONS.md): what was chosen and why. [docs/MEASUREMENTS.md](docs/MEASUREMENTS.md): how fast it is.

## Start it on your own machine

You need Docker. The smallest way, with everything in one folder and no other database (SQLite):

```sh
docker run -d --name kortopia -p 127.0.0.1:8080:8080 -v kortopia:/data \
  -e KORTOPIA_ADMIN_USERNAME=me -e KORTOPIA_ADMIN_PASSWORD='at least 12 characters of your own' \
  ghcr.io/frankbille/kortopia-server:latest
curl http://localhost:8080/api/v1/server
```

Or with PostgreSQL, as it should run for real. Get [docker-compose.yml](docker-compose.yml), and in the same folder:

```sh
cat > .env <<EOF
KORTOPIA_DB_PASSWORD=$(openssl rand -hex 24)
KORTOPIA_ADMIN_USERNAME=me
KORTOPIA_ADMIN_PASSWORD=$(openssl rand -hex 12)
EOF
docker compose up -d
```

The administrator's password is then in `.env`. From the code: `./gradlew bootRun` with the same two `KORTOPIA_ADMIN_` variables set. It fetches the Java it needs, and keeps its data in `data/`.

Then sign in, and make a key for the program that delivers cards:

```sh
curl -s localhost:8080/api/v1/auth/sign-in -H 'Content-Type: application/json' \
  -d '{"login": "me", "password": "...", "device": "my computer"}'                      # gives "key": "kps_..."
curl -s localhost:8080/api/v1/admin/sync-keys -H 'Authorization: Bearer kps_...' \
  -H 'Content-Type: application/json' -d '{"name": "nightly sync"}'                     # gives "key": "kpk_...", only this once
```

## Deploy in Coolify

1. In your project: **+ New**, then **Docker Compose Empty**. Paste [docker-compose.coolify.yml](docker-compose.coolify.yml). Don't connect the repository
   instead: Coolify can't back up a database in a compose file that comes from git.
2. **Environment variables**: fill in `KORTOPIA_ADMIN_USERNAME` and `KORTOPIA_ADMIN_PASSWORD` (at least 12 characters). Coolify makes the database's password itself. The rest can wait.
3. **Domain**: on the service `app`, write your address with the port, such as `https://cards.example.org:8080`. The port only tells Coolify where the server
   listens; people use the address without it. Coolify gets the certificate. It must be https, or the app can't use it.
4. **Volumes**: there are two, `database` and `images`. Both are made by themselves. Never delete them.
5. **Deploy**, and look at `https://cards.example.org/api/v1/server`.
6. **Backup**: see below. Turn on Coolify's scheduled backup of `db`, and choose a place that isn't the same machine.
7. **Update**: "Pull latest images and restart". To stay on one version, set `KORTOPIA_VERSION` to a tag such as `sha-0123456789ab`.

A delivery has to be received within 60 seconds, which is the limit of the proxy in Coolify. That is enough for all cards or a day's prices, but on a slow connection, send fewer pictures at a time.

These steps follow Coolify's documentation of December 2026. The file has been started with plain Docker, but not in a real Coolify yet.

## Settings

All are environment variables. The server refuses to start if something is missing or unsafe, and says what.

| Variable | Default | What it does |
|---|---|---|
| `KORTOPIA_ADMIN_USERNAME`, `KORTOPIA_ADMIN_PASSWORD` | none | The first administrator, made when there are no users yet. The password needs 12 characters. Afterwards they do nothing |
| `KORTOPIA_ADMIN_EMAIL` | none | The first administrator's email |
| `KORTOPIA_DB_URL` | none: SQLite | `jdbc:postgresql://host:5432/name` |
| `KORTOPIA_DB_USER`, `KORTOPIA_DB_PASSWORD` | none | For PostgreSQL. The password needs 12 characters |
| `KORTOPIA_DATA_DIR` | `/data` in the image | The pictures, and SQLite's database |
| `KORTOPIA_PUBLIC_CATALOG` | `false` | `true`: anybody can read cards, prices and pictures without signing in. They are other people's: think before you hand them out |
| `KORTOPIA_SIGN_UP` | `false` | `true`: anybody can make a user. It then also tells whether a username is taken |
| `KORTOPIA_TRUST_PROXY` | `false` | `true` behind a proxy, and **only** then: it says who is asking, which limits how often one address can try to sign in |
| `KORTOPIA_SESSION_DAYS` | `180` | How long a device stays signed in without being used |
| `KORTOPIA_PUBLIC_URL` | none | The server's https address. Needed for signing in with a provider |
| `KORTOPIA_APP_REDIRECT` | `dk.frankbille.kortopia:/signed-in` | The app's own address, where a sign-in with a provider ends |
| `KORTOPIA_OIDC_MAIN_ISSUER` | none | Turns on signing in with a provider (OpenID Connect): its issuer address |
| `KORTOPIA_OIDC_MAIN_CLIENTID`, `..._CLIENTSECRET` | none | From the provider. The secret can be left out if the provider allows it |
| `KORTOPIA_OIDC_MAIN_NAME` | `main` | What the app calls it |
| `KORTOPIA_VERSION` | `latest` | Only for the compose files: which image to use |
| `KORTOPIA_PORT` | `8080` | Only for `docker-compose.yml`: the port on this machine |
| `JDK_JAVA_OPTIONS` | see the `Dockerfile` | Java's own settings, such as `-Xmx256m`. Setting it replaces them all |

For more providers, add variables with another word than `MAIN`. At the provider, register the address
`https://<your server>/api/v1/auth/oidc/main/callback`, with the same word in small letters.

Tags of the image: `latest` is the newest on `main`, `sha-<12 characters>` is one exact version and never moves, and `1.2.3` is a release.

## Backup and restore

There are two things to save: the database, and the pictures. The database is the one that can't be made again. With the compose file:

```sh
docker compose exec -T db pg_dump -U kortopia -Fc kortopia > kortopia.dump
docker compose exec -T app tar -C /data -cf - images > images.tar
```

Restore, into an empty server:

```sh
docker compose stop app
docker compose exec -T db dropdb -U kortopia --force kortopia
docker compose exec -T db createdb -U kortopia kortopia
docker compose exec -T db pg_restore -U kortopia -d kortopia --exit-on-error < kortopia.dump
docker compose start app
docker compose exec -T app tar -C /data -xf - < images.tar
```

Then, **always after a restore**, tell the phones to fetch everything again. Otherwise they can miss changes, since their place in the list of changes is from a time that has been undone:

```sh
curl -X POST localhost:8080/api/v1/admin/expire-cursors -H 'Authorization: Bearer kps_...'
```

The phones then also send what they have and the backup didn't, so what was added since the backup comes back. Pictures that are missing are delivered again by the next sync.

With SQLite, everything is in one volume. Stop the server first, so that the copy is whole:

```sh
docker stop kortopia
docker run --rm -v kortopia:/data:ro -v "$PWD":/backup alpine:3 tar -C /data -cf /backup/kortopia.tar .
docker start kortopia
```

Restore with `tar -C /data -xf /backup/kortopia.tar` into a new volume in the same way, without `:ro`, and then expire the cursors as above.

**Updating**: the database is changed by itself when a new version starts. Going back to an older version may need the backup from before, so make one first.
A new **major** version of PostgreSQL (18 to 19) can't read the old data: make a backup, start with an empty `database` volume, and restore.
