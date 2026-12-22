CREATE TABLE IF NOT EXISTS static_agency (
    "date" DATE,
    id VARCHAR(255),
    "name" VARCHAR(255) NOT NULL,
    CONSTRAINT pk_static_agency PRIMARY KEY ("date", id)
) PARTITION BY RANGE("date");

GRANT TRUNCATE ON static_agency TO salaradio_root;

SELECT partman.create_partition(
    p_parent_table => 'public.static_agency',
    p_control => 'date',
    p_interval => '1 day',
    p_premake => 4
);

CREATE TABLE IF NOT EXISTS static_stops (
    "date" DATE,
    id VARCHAR(255),
    code VARCHAR(255) NULL,
    "name" VARCHAR(255) NULL,
    "position" GEOGRAPHY(Point, 4326) NULL,
    location_type INT NULL,
    parent_station VARCHAR(255) NULL,
    CONSTRAINT pk_static_stops PRIMARY KEY ("date", id)
) PARTITION BY RANGE("date");

GRANT TRUNCATE ON static_stops TO salaradio_root;

SELECT partman.create_partition(
    p_parent_table => 'public.static_stops',
    p_control => 'date',
    p_interval => '1 day',
    p_premake => 4
);

CREATE TABLE IF NOT EXISTS static_routes (
    "date" DATE,
    id VARCHAR(255),
    agency VARCHAR(255) NULL,
    route_short_name VARCHAR(255) NULL,
    route_long_name VARCHAR(255) NULL,
    route_desc VARCHAR(255) NULL,
    route_type INT NOT NULL,
    route_color CHAR(6) DEFAULT 'FFFFFF' NOT NULL,
    route_text_color CHAR(6) DEFAULT '000000' NOT NULL,
    CONSTRAINT pk_static_routes PRIMARY KEY ("date", id)
) PARTITION BY RANGE("date");

GRANT TRUNCATE ON static_routes TO salaradio_root;

SELECT partman.create_partition(
    p_parent_table => 'public.static_routes',
    p_control => 'date',
    p_interval => '1 day',
    p_premake => 4
);

CREATE TABLE IF NOT EXISTS static_trips (
    "date" DATE,
    id VARCHAR(255),
    route_id VARCHAR(255) NOT NULL,
    trip_headsign VARCHAR(255) NULL,
    trip_short_name VARCHAR(255) NULL,
    direction_id BOOLEAN NULL,
    shape_id VARCHAR(255) NULL,
    wheelchair_accessible INT DEFAULT 0 NOT NULL,
    bikes_allowed INT DEFAULT 0 NOT NULL,
    CONSTRAINT pk_static_trips PRIMARY KEY ("date", id)
) PARTITION BY RANGE("date");

GRANT TRUNCATE ON static_trips TO salaradio_root;

SELECT partman.create_partition(
    p_parent_table => 'public.static_trips',
    p_control => 'date',
    p_interval => '1 day',
    p_premake => 4
);

CREATE TABLE IF NOT EXISTS static_stop_times (
    "date" DATE,
    trip_id VARCHAR(255),
    arrival_time INT NULL,
    departure_time INT NULL,
    stop_id VARCHAR(255) NULL,
    stop_sequence SMALLINT,
    pickup_type INT NULL,
    drop_off_type INT NULL,
    shape_dist_travelled REAL NULL,
    CONSTRAINT pk_static_stop_times PRIMARY KEY ("date", trip_id, stop_sequence)
) PARTITION BY RANGE("date");

GRANT TRUNCATE ON static_stop_times TO salaradio_root;

SELECT partman.create_partition(
    p_parent_table => 'public.static_stop_times',
    p_control => 'date',
    p_interval => '1 day',
    p_premake => 4
);

CREATE TABLE IF NOT EXISTS static_shapes (
    "date" DATE,
    id VARCHAR(255),
    shape_point GEOGRAPHY(Point, 4326) NOT NULL,
    shape_pt_sequence INT,
    shape_dist_travelled REAL NULL,
    CONSTRAINT pk_static_shapes PRIMARY KEY ("date", id, shape_pt_sequence)
) PARTITION BY RANGE("date");

GRANT TRUNCATE ON static_shapes TO salaradio_root;

SELECT partman.create_partition(
    p_parent_table => 'public.static_shapes',
    p_control => 'date',
    p_interval => '1 day',
    p_premake => 4
);

UPDATE partman.part_config
SET retention = '7 days',
    retention_keep_table = false,
    infinite_time_partitions = true,
    inherit_privileges = true
WHERE parent_table = 'public.static_agency' OR parent_table = 'public.static_stops'
OR parent_table = 'public.static_routes' OR parent_table = 'public.static_trips'
OR parent_table = 'public.static_stop_times' OR parent_table = 'public.static_shapes';

SELECT partman.reapply_privileges('public.static_agency');
SELECT partman.reapply_privileges('public.static_stops');
SELECT partman.reapply_privileges('public.static_routes');
SELECT partman.reapply_privileges('public.static_trips');
SELECT partman.reapply_privileges('public.static_stop_times');
SELECT partman.reapply_privileges('public.static_shapes');