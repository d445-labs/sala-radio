# Sala Radio 🚌📡

Modular Monolith open-source suite for real-time ingestion, auditing, and monitoring of public transport data in Tuscany. While the ingestion pipeline collects data across the entire regional Optimal Territorial Area (ATO), anomaly detection rules, dashboards, and analysis tools are currently designed and optimized around the urban public transport network of Florence.

> **Project Status:** The core GTFS-RT ingestion and database management modules are currently complete and operational. Anomaly detection, data cleaning, and analysis tools (such as LiveMap, Graphic Timetables, and monitoring dashboards) are under active development.

## ✨ Key Features

* **Concurrent GTFS-RT Ingestion:** Parallel and independent downloading of `.pb` feeds (`VehiclePosition` and `TripUpdate`) every 30 seconds, featuring header timestamp validation to avoid duplicate processing and automatic tick-skipping during network delays.

* **Event-Driven Architecture:** Independent services communicate asynchronously using `PostgreSQL NOTIFY/LISTEN` and Multi-Version Concurrency Control (MVCC) to ensure data integrity without redundant processing.

* **Time-Series Optimized Database:** Built on PostgreSQL + PostGIS with automated daily partitioning and retention via `pg_partman`.

* **Integrated Migration Center:** Built-in schema integrity verification and SQL migration management directly via CLI.

## 🛠️ Tech Stack

* **Language & Runtime:** Kotlin, Coroutines, Ktor (Client & Server CIO), Koin (DI), Clikt (CLI)

* **Database & Persistence:** PostgreSQL, PostGIS, `pg_partman`, JetBrains Exposed, Flyway

* **Data Format:** Google Protocol Buffers (`gtfs-realtime`)

* **Deployment:** Docker & Docker Compose

## 🚀 Quickstart (Docker)

1. **Build the executable JAR:**

   ```bash
   ./gradlew :cli:shadowJar
   ```

2. **Generate environment variables and start the database:**
   Run the helper script in `staging/` to generate the `.env` configuration with randomized passwords for all database roles (`root`, `admin`, `tools`, `external`):

   ```bash
   ./staging/gen-env.sh
   docker compose -f docker-compose.staging.yml --env-file staging/compose.env up -d postgis
   ```

3. **Run database migrations:**
   Execute Migration Center commands using your host UID/GID (to keep file permissions aligned on mounted volumes) and authenticate with valid database credentials (such as the admin user generated in staging/compose.env):

   ```bash
   docker compose -f docker-compose.staging.yml --env-file staging/compose.env run --rm --user "$(id -u):$(id -g)" migrate migrate
   docker compose -f docker-compose.staging.yml --env-file staging/compose.env run --rm --user "$(id -u):$(id -g)" migrate validate
   ```

4. **Start the core application and view logs:**

   ```bash
   docker compose -f docker-compose.staging.yml --env-file staging/compose.env up -d app
   docker compose -f docker-compose.staging.yml --env-file staging/compose.env logs -f app
   ```

## ⚠️ Known Issues

* **Migration Center (`generate-script`):** Automatic migration script generation via the `generate-script` command is currently broken due to an upstream compatibility issue with JetBrains Exposed. Schema integrity checks and manual migration execution remain fully functional.

## 🗺️ Roadmap

* [x] Concurrent GTFS-RT ingestion and logging (`VehiclePosition` and `TripUpdate`)

* [x] Automated database partitioning with `pg_partman`

* [x] Migration Center (schema verification & migration execution)

* [ ] Static GTFS data ingestion and caching

* [ ] **AnomalyDetector:** detection of orphan trips, feed anomalies and AVM-logged and unlogged regulation actions

* [ ] **DataCleaning:** historical trip consolidation and data cleaning

* [ ] **API & Analysis Tools:** WebSocket server and client apps/dashboards (including **LiveMap** with real-time vehicle status indicators, **Graphic Timetables**, and operational dashboards)

## 📄 License & Data Disclaimer

The **Sala Radio** source code is licensed under the **Apache License 2.0** (see the `LICENSE` file for details).

**Data Ownership Notice:** This repository provides exclusively the software for acquiring and analyzing transit feeds. The GTFS and GTFS-RT feeds downloaded during execution remain the property of their respective transit agencies or Open Data portals and are governed by their own terms of use and licenses.