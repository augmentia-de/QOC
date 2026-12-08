# Backup, Restore und PITR

QOC speichert Sessions, Events, Projektionen und Workflow-Spezifikationen in
der konfigurierten Datenbank. Dieses Runbook beschreibt den operativen
Mindeststandard. Die Skripte liegen unter `scripts/`.

## Verantwortlichkeiten

| Thema | Verantwortlich |
|---|---|
| Datenbank-Backups | Plattform/DB-Betrieb |
| WAL-Archivierung und PITR | PostgreSQL-Betrieb |
| Restore-Entscheidung | Incident-Lead |
| QOC-Neustart nach Restore | QOC-Betrieb |

QOC selbst archiviert keine WAL-Segmente. PITR ist eine Eigenschaft der
externen PostgreSQL-Instanz.

## PostgreSQL – logisches Backup

```bash
export PGDATABASE=qoc
export BACKUP_DIR=/var/backups/qoc
cd /path/to/qoc
./scripts/db-backup.sh
```

Das Skript ruft `pg_dump --format=custom` auf. Für große Datenbanken ist ein
täglicher Lauf plus Aufbewahrung nach der betrieblichen Retention-Policy
vorgesehen. Backups müssen verschlüsselt und außerhalb des QOC-Hosts
gespeichert werden.

Restore:

```bash
export PGDATABASE=qoc
./scripts/db-restore.sh /var/backups/qoc/qoc-<stamp>.dump --force
```

`--force` ist Absicht: der Restore überschreibt die Zieldatenbank. Vorher
QOC stoppen und ein Sicherheitsbackup des aktuellen Zustands ziehen.

## PostgreSQL – PITR

Voraussetzungen in `postgresql.conf`:

```text
wal_level = replica
archive_mode = on
archive_command = 'test ! -f /var/lib/postgresql/wal-archive/%f && cp %p /var/lib/postgresql/wal-archive/%f'
```

Alternativ `archive_library`/`pgBackRest`/`WAL-G` nach Plattformstandard.
Ohne funktionierende WAL-Archivierung gibt es kein PITR.

Basisbackup:

```bash
pg_basebackup -D /var/backups/qoc/base-$(date -u +%Y%m%dT%H%M%SZ) \
  -F tar -z -X stream -P
```

Restore auf einen Zeitpunkt:

1. QOC stoppen.
2. Datenverzeichnis sichern und durch das Basisbackup ersetzen.
3. In `postgresql.auto.conf` ergänzen:

   ```text
   restore_command = 'cp /var/lib/postgresql/wal-archive/%f %p'
   recovery_target_time = '2026-12-08 09:30:00+00'
   recovery_target_action = 'promote'
   ```

4. `recovery.signal` im Datenverzeichnis anlegen.
5. PostgreSQL starten und den Recovery-Log prüfen.
6. QOC starten und `/api/health` sowie eine Stichprobe von Sessions prüfen.

## SQLite – Dev/Test

SQLite ist nur für Dev/Test vorgesehen. Im laufenden Betrieb zuerst einen
Checkpoint ausführen, dann die Datei kopieren:

```bash
sqlite3 "$ENGINE_DB_PATH" 'PRAGMA wal_checkpoint(TRUNCATE);'
ENGINE_DB_KIND=sqlite ./scripts/db-backup.sh
```

Restore wie bei PostgreSQL mit `--force`; QOC vorher stoppen.

## Verifikation nach jedem Restore

```bash
curl -fsS http://127.0.0.1:8080/api/health
```

Zusätzlich prüfen:

- letzte Sessions und deren `time_updated`
- letzter Workflow-Run und dessen Status
- Audit-/Event-Historie für die betroffene Session
- bei aktiviertem Projektions-Monitor: `GET /api/admin/projections/drift`

## Retention

Die QOC-Retention löscht Sessions, Events und Audit-Daten. Sie ersetzt keine
Datenbank-Backups. Datenbank-Backups müssen mindestens so lange aufbewahrt
werden wie die geschäftlich required Recovery-Zeit.
