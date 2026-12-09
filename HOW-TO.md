# HOW-TO

Kurzreferenz zum Bauen und Starten. Details: [`run/README.md`](run/README.md),
Profile: [`run/config/profiles/README.md`](run/config/profiles/README.md).

## Bauen

| Ziel | Befehl |
|---|---|
| Tests | `mvn test` |
| Commit-Gate | `mvn verify` |
| Voller lokaler Gate | `./run/ci.sh` |
| JVM-App | `./run/build.sh jvm` |
| Engine-only | `./run/build.sh engine-only` |
| UI bauen/kopieren | `./run/build.sh ui` |
| Native (Docker) | `./run/build.sh native-full --docker-native` |

`./run/build.sh` ohne Argumente zeigt alle Varianten.

## Starten

| Ziel | Befehl |
|---|---|
| Host + UI | `./start-host.sh up` |
| Host mit Profil | `PROFILE=factory ./start-host.sh up` |
| Stoppen / Logs | `./start-host.sh down` / `./start-host.sh logs` |
| Quarkus Dev direkt | `./start.sh` |
| Secure + Keycloak | `./start-secure.sh up` |
| Native Binary | `./start-native.sh` (nach `./run/build.sh native-full`) |

Profile: `chat`, `factory`, `inmemory`, `team-chat`, `team-factory`.
