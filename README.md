# Kortopia server

The home of cards, prices, pictures, users and portfolios for [Kortopia](https://github.com/frankbille/kortopia), an app for collectors of physical trading cards.
The app works offline and has its own copy of everything; the server keeps the devices in step and the portfolios safe.

**This is only code.** It holds no cards, prices, pictures or fingerprints for the scanner. Another program delivers those through the API, and they belong to others: by default
they can only be read by somebody who is signed in.

- [docs/API.md](docs/API.md): how to deliver cards, prices, pictures and fingerprints, and how the app syncs, with examples. The contract is [api/openapi.yaml](api/openapi.yaml).
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): how it is built, how to test it, and known pitfalls.
- [docs/DECISIONS.md](docs/DECISIONS.md): what was chosen and why. [docs/MEASUREMENTS.md](docs/MEASUREMENTS.md): how fast it is.

## Start it on your own machine

You need Docker. Get [docker-compose.yml](docker-compose.yml), which has the server and its PostgreSQL, and in the same folder:

```sh
cat > .env <<EOF
KORTOPIA_DB_PASSWORD=$(openssl rand -hex 24)
KORTOPIA_ADMIN_USERNAME=me
KORTOPIA_ADMIN_PASSWORD=$(openssl rand -hex 12)
EOF
docker compose up -d
curl http://localhost:8080/api/v1/server
```

The administrator's password is then in `.env`. From the code: `./gradlew bootRun`, with the two `KORTOPIA_ADMIN_` variables and the three `KORTOPIA_DB_` variables below set. It fetches the Java it needs, and
keeps the pictures in `data/`. For a PostgreSQL to try things out with:

```sh
docker run -d --name kortopia-try-db -p 127.0.0.1:5432:5432 \
  -e POSTGRES_DB=kortopia -e POSTGRES_USER=kortopia -e POSTGRES_PASSWORD="$KORTOPIA_DB_PASSWORD" postgres:18-alpine
```

Then sign in, and make a key for the program that delivers cards:

```sh
curl -s localhost:8080/api/v1/auth/sign-in -H 'Content-Type: application/json' \
  -d '{"login": "me", "password": "...", "device": "my computer"}'                      # gives "key": "kps_..."
curl -s localhost:8080/api/v1/admin/sync-keys -H 'Authorization: Bearer kps_...' \
  -H 'Content-Type: application/json' -d '{"name": "nightly sync"}'                     # gives "key": "kpk_...", only this once
```

With the [backoffice](#groups-and-the-backoffice), keys are made and withdrawn there.

## Deploy in Coolify

1. In your project: **+ New**, then **Docker Compose Empty**. Paste [docker-compose.coolify.yml](docker-compose.coolify.yml). Don't connect the repository
   instead: Coolify can't back up a database in a compose file that comes from git.
2. **Environment variables**: fill in `KORTOPIA_ADMIN_USERNAME` and `KORTOPIA_ADMIN_PASSWORD` (at least 12 characters). Coolify makes the database's password itself. The rest can wait.
3. **Domain**: on the service `app`, write your address with the port, such as `https://cards.example.org:8080`. The port only tells Coolify where the server
   listens; people use the address without it. Coolify gets the certificate. It must be https, or the app can't use it.
4. **Volumes**: there are two, `database` and `images`. Both are made by themselves. Never delete them.
5. **Deploy**, and look at `https://cards.example.org/api/v1/server`.
6. **Backup**: see below. Turn on Coolify's scheduled backup of `db`, and choose a place that isn't the same machine.
7. **Update**: "Pull latest images and restart", or let it happen by itself, see below. To stay on one version, set `KORTOPIA_VERSION` to a tag such as `sha-0123456789ab`.

Make the service by hand, as above, also if you otherwise use Coolify's API: a token that is limited to one project can't put the first service on a server.

A delivery has to be received within 60 seconds, which is the limit of the proxy in Coolify. That is enough for all cards or a day's prices, but on a slow connection, send fewer pictures at a time.

The file runs in a real Coolify 4.7.13, with https and with sign-in through a provider set up (December 2026).

### Update by itself

When a change reaches `main`, the tests have passed and the image is published, the last job in [build.yml](.github/workflows/build.yml) asks Coolify to fetch `latest` and start it.
It then waits up to 5 minutes for the server to say that it runs that commit, or a newer one, and fails with what to look at if it doesn't. Set it up once the service runs:

1. **Coolify, Settings > Advanced**: turn on **API access**. GitHub must be able to reach Coolify over https. Leave **Allowed IPs** open, as GitHub's machines have no fixed addresses.
2. **Coolify, Keys & Tokens > API Tokens > New token**: only the permission `deploy` (clear `read`), and under **Access** only this one service. Copy the token, as it is shown only once.
   When it expires, the job fails and says so.
3. **Coolify, the service's Webhooks**: copy the **Deploy Webhook (auth required)**.
4. **GitHub, Settings > Environments**: make `production`, and let only the branch `main` deploy to it.
5. **In that environment**, add three secrets. Not variables: the logs of a public repository can be read by anybody.

   | Secret | What it is |
   |---|---|
   | `COOLIFY_DEPLOY_URL` | The whole deploy webhook |
   | `COOLIFY_TOKEN` | The token |
   | `SERVER_URL` | The server's address, such as `https://cards.example.org`, without a slash at the end |

6. In Coolify, `KORTOPIA_VERSION` must be empty or `latest`. If it is set to one version, the server stays there and the job fails.

The job only runs in this repository. In a fork it is skipped; change the name in its `if` to use it there, and `IMAGE` too.
Coolify 4.8 will have "trusted publishers", which need no stored token ([coolify-action](https://github.com/coollabsio/coolify-action)): the better way once it is out of testing.

## Settings

All are environment variables. The server refuses to start if something is missing or unsafe, and says what.

| Variable | Default | What it does |
|---|---|---|
| `KORTOPIA_ADMIN_USERNAME`, `KORTOPIA_ADMIN_PASSWORD` | none | The first administrator, made when there are no users yet. The password needs 12 characters. Afterwards they do nothing |
| `KORTOPIA_ADMIN_EMAIL` | none | The first administrator's email |
| `KORTOPIA_DB_URL` | none | The PostgreSQL database, such as `jdbc:postgresql://host:5432/name`. Needed: the server doesn't start without it |
| `KORTOPIA_DB_USER`, `KORTOPIA_DB_PASSWORD` | none | Who the server is to the database. The password needs 12 characters |
| `KORTOPIA_DATA_DIR` | `/data` in the image | The pictures |
| `KORTOPIA_PUBLIC_CATALOG` | `false` | `true`: anybody can read cards, prices and pictures without signing in. They are other people's: think before you hand them out |
| `KORTOPIA_SIGN_UP` | `false` | `true`: anybody can make a user. It then also tells whether a username is taken. Not together with a users' group |
| `KORTOPIA_EXCHANGE_RATES` | `true` | `false`: fetch no exchange rates. Otherwise the server gets them from the European Central Bank once every working day, see below |
| `KORTOPIA_EXCHANGE_RATES_URL` | the bank's file | Another address with a file of the same kind, for trying things out |
| `KORTOPIA_SCAN_RESULTS` | `true` | `false`: take in no results of scans, and the app is told so. Users can still see and delete what is there |
| `KORTOPIA_SCAN_DAYS` | `365` | How many days after it was made a scan is deleted, from 1 to 3650 |
| `KORTOPIA_SCANS_PER_USER` | `10000` | The most scans a user can have, and as many replays of them, from 1 to 100000. The oldest go first |
| `KORTOPIA_TRUST_PROXY` | `false` | `true` behind a proxy, and **only** then: it says who is asking, which limits how often one address can try to sign in |
| `KORTOPIA_SESSION_DAYS` | `180` | How long a device stays signed in without being used |
| `KORTOPIA_PUBLIC_URL` | none | The server's https address. Needed for signing in with a provider |
| `KORTOPIA_APP_REDIRECT` | `dk.frankbille.kortopia:/signed-in` | The app's own address, where a sign-in with a provider ends |
| `KORTOPIA_OIDC_MAIN_ISSUER` | none | Turns on signing in with a provider (OpenID Connect): its issuer address |
| `KORTOPIA_OIDC_MAIN_CLIENTID`, `..._CLIENTSECRET` | none | From the provider. The secret can be left out if the provider allows it |
| `KORTOPIA_OIDC_MAIN_NAME` | `main` | What the app calls it |
| `KORTOPIA_OIDC_MAIN_USERSGROUP` | none | Only people in this group at the provider may use the app, and they get a user by themselves. See [Groups and the backoffice](#groups-and-the-backoffice) |
| `KORTOPIA_OIDC_MAIN_ADMINSGROUP` | none | People in this group may use the backoffice. Without it there is no backoffice |
| `KORTOPIA_OIDC_MAIN_GROUPSSCOPE` | `groups` | What the server asks the provider for, to be told the groups. For Pocket ID: `client_groups`. If yours needs nothing special: `openid` |
| `KORTOPIA_OIDC_MAIN_GROUPSCLAIM` | the scope | Where in the provider's answer the groups are |
| `KORTOPIA_GROUP_DAYS` | `30` | With a users' group: how many days somebody stays signed in when the provider says nothing about them, because the app isn't used or the provider can't be reached |
| `KORTOPIA_VERSION` | `latest` | Only for the compose files: which image to use |
| `KORTOPIA_PORT` | `8080` | Only for `docker-compose.yml`: the port on this machine |
| `JDK_JAVA_OPTIONS` | see the `Dockerfile` | Java's own settings, such as `-Xmx224m`. Setting it replaces them all |

For more providers, add variables with another word than `MAIN`. At the provider, register the address
`https://<your server>/api/v1/auth/oidc/main/callback`, with the same word in small letters.

**Exchange rates** are the only thing the server fetches from the internet by itself, apart from signing in with a provider. It asks `www.ecb.europa.eu` for one public file, and sends nothing about
the server, its users or their cards. If it doesn't work, everything else goes on, the last rates stay, and the log says so. What was fetched is still given to the app when it is turned off.
In Coolify, add `KORTOPIA_EXCHANGE_RATES` with `false` to the environment variables; a service made from an older compose file needs the line from [docker-compose.coolify.yml](docker-compose.coolify.yml) too.

### Groups and the backoffice

The backoffice is a small website on the server, at `https://<your server>/backoffice`, that shows how the server is doing, which cards it has, what is missing, and how the prices move.
An administrator also looks after the users, the sync keys and what is delivered there. One signs in to it with a provider, never with a password.
The provider's groups decide who may do that, and who may use the app. With [Pocket ID](https://pocket-id.org) 3.1 or newer:

1. **Administration > Groups**: make two groups, such as `kortopia-users` and `kortopia-admins`, and put people in them. Somebody can be in both. It is the **name** that counts, not the friendly name, and
   capital letters matter.
2. **Administration > Clients > the server's client > Access**: choose **Selected groups** and tick **both** groups. With "All users", Pocket ID leaves `client_groups` empty, and then nobody gets in.
   The client's callback address stays as it is; the backoffice uses the same one.
3. On the server, first only the administrators' group. Nothing changes for the app yet:

   ```sh
   KORTOPIA_OIDC_MAIN_ADMINSGROUP=kortopia-admins
   KORTOPIA_OIDC_MAIN_GROUPSSCOPE=client_groups
   ```
4. Open `/backoffice` and sign in. Pocket ID asks once whether the server may see your groups: leave it ticked. If you get in, the groups arrive as they should.
5. Then the users' group, `KORTOPIA_OIDC_MAIN_USERSGROUP=kortopia-users`. From now on it decides who may use the app. `KORTOPIA_SIGN_UP` must be `false`, or the server won't start.
   The next time somebody signs in from the app, Pocket ID also asks about **offline access**. Leave it ticked: it is what lets them stay signed in.
   Whoever is signed in already signs in once more, at the latest 30 days after they last did so with the provider. It is the same user, and the phone keeps what it has.

What then happens:

- Somebody new in the users' group gets a user the first time they sign in. Whoever signs in with the provider already keeps their user and portfolio. An administrator without the users' group can't use the app.
- **Somebody with only a password isn't known by the provider**, so the group doesn't count for them. If they come with the provider and have the same name or email as a user here, they get `no_user` rather than a second, empty
  user. They sign in with the password and add the provider in the app (`POST /api/v1/me/identities`), or an administrator writes their email from the provider on the user.
- **Whoever uses the app stays signed in.** While it is in use, the server asks the provider about once an hour whether they still may. Whoever doesn't use it for 30 days signs in again. The time is set at the provider, in Pocket ID as
  *Refresh token inactivity timeout* on the client, and here with `KORTOPIA_GROUP_DAYS`. The shorter one counts, so change both.
- **Taken out of the users' group, or turned off at the provider**: out of the app about an hour later, when it is used. If the provider can't be reached, it goes on for up to 30 days after its last answer. To do it at once, turn their user off
  under **Users** in the backoffice. Do both: somebody who is still in the group, and changes both name and email there, is a new person to the server.
  Their portfolio is never deleted.
- **Deleting a user doesn't keep anybody out.** While they are in the group, they get a new and empty user the next time they sign in. Turning them off, or taking them out of the group, does.
- **A portfolio that was built on the wrong user can be moved** to one without cards, with its whole history: **Move the cards** on the user's page. Let the devices of the one who has the cards sync first, as changes that they haven't sent are lost. It can be moved back in the same way.
- **Nobody can turn off or delete themselves in the backoffice**, and the last administrator with a password is always kept. If the provider is away and you have no password, `KORTOPIA_ADMIN_` doesn't help: it is only used while there are no users.
- **An account that was made again at the provider** is another person to the server, and gets `no_user`. Write the email on the user (`PATCH /api/v1/admin/users/<id>` with `{"email": "..."}`), and
  call `DELETE /api/v1/admin/users/<id>/identities`. The next time they sign in, they have their portfolio again. An administrator signs in with the password and adds the provider instead.
- **Taken out of the administrators' group**: out of the backoffice within 8 hours.
- Somebody the provider knows can't sign in with a password instead. An administrator with a password can: that is the way in when the provider is away.
- The tokens that the server asks with are in the database, but can only be read with a key that is on the phone.
- **Another provider** has to know the scope `offline_access`, and say so. Otherwise everybody signs in again every 30 days (`KORTOPIA_GROUP_DAYS`), and it can take as long before somebody is out.
- **To go back**, empty the settings again. The backoffice is gone, and the app works as before.

Tags of the image: `latest` is the newest on `main`, `sha-<12 characters>` is one exact version and never moves, and `1.2.3` is a release.

## Backup and restore

There are two things to save: the database, and the pictures. The database is the one that can't be made again. With the compose file:

```sh
docker compose exec -T db pg_dump -U kortopia -Fc kortopia > kortopia.dump
docker compose exec -T app tar -C /data -cf - images > images.tar
```

The scanner's fingerprints make the first one about 130 MB larger. They can be made again: with `--exclude-table-data=card_fingerprint` after `-Fc` they aren't in it, and after a restore the next sync delivers all of them.

Restore, into an empty server:

```sh
docker compose stop app
docker compose exec -T db dropdb -U kortopia --force kortopia
docker compose exec -T db createdb -U kortopia kortopia
docker compose exec -T db pg_restore -U kortopia -d kortopia --exit-on-error < kortopia.dump
docker compose start app
docker compose exec -T app tar -C /data -xf - < images.tar
```

Then, **always after a restore**, tell the phones to fetch everything again. Otherwise they can miss changes, since their place in the list of changes is from a time that has been undone.
It is under **Maintenance** in the backoffice, or:

```sh
curl -X POST localhost:8080/api/v1/admin/expire-cursors -H 'Authorization: Bearer kps_...'
```

**Was a portfolio moved to another user after the backup was made?** Move it again first, and at once: when the phones of the one who got the cards sync, they send them all again, and then both users have them.

The phones then also send what they have and the backup didn't, so what was added since the backup comes back. Pictures and fingerprints that are missing are delivered again by the next sync.

**Updating**: the database is changed by itself when a new version starts. Going back to an older version may need the backup from before, so make one first.
A new **major** version of PostgreSQL (18 to 19) can't read the old data: make a backup, start with an empty `database` volume, and restore.
