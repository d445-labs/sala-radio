CREATE TABLE IF NOT EXISTS vehicle_position_log (
    id SERIAL NOT NULL,
    vehicle_label VARCHAR(255) NOT NULL,
    vehicle_license_plate VARCHAR(64) NOT NULL,
    "position" GEOGRAPHY(Point, 4326) NOT NULL,
    odometer DOUBLE PRECISION NOT NULL,
    trip_id VARCHAR(255) NULL,
    trip_start_date DATE NULL,
    trip_route_id VARCHAR(255) NULL,
    trip_direction_id BOOLEAN NULL,
    current_stop_sequence SMALLINT NULL,
    stop_id VARCHAR(255) NULL,
    current_status VARCHAR(255) NULL,
    occupancy_status VARCHAR(255) NULL,
    "timestamp" TIMESTAMP WITH TIME ZONE NOT NULL
) PARTITION BY RANGE ("timestamp");

CREATE TABLE IF NOT EXISTS stop_time_log (
    trip_id VARCHAR(255),
    start_date DATE,
    route_id VARCHAR(100) NOT NULL,
    trip_schedule_relation VARCHAR(20) NOT NULL,
    stop_sequence SMALLINT,
    stop_id VARCHAR(100) NOT NULL,
    stop_schedule_relation VARCHAR(20) NOT NULL,
    arrival_time INT NULL,
    arrival_delay INT NULL,
    departure_time INT NULL,
    departure_delay INT NULL,
    vehicle_label VARCHAR(64) NULL,
    vehicle_license_plate VARCHAR(64) NULL,
    "timestamp" TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stop_time_log PRIMARY KEY (trip_id, start_date, stop_sequence)
) PARTITION BY RANGE (start_date);

CREATE SEQUENCE IF NOT EXISTS vehicle_position_log_id_seq
    START WITH 1
    MINVALUE 1
    MAXVALUE 9223372036854775807;

SELECT partman.create_partition(
    p_parent_table => 'public.vehicle_position_log',
    p_control => 'timestamp',
    p_interval => '1 day',
    p_premake => 4
);

SELECT partman.create_partition(
    p_parent_table => 'public.stop_time_log',
    p_control => 'start_date',
    p_interval => '1 day',
    p_premake => 4
);

UPDATE partman.part_config
SET retention = '2 months',
    retention_keep_table = false
WHERE parent_table = 'public.vehicle_position_log';

UPDATE partman.part_config
SET retention = '7 days',
    retention_keep_table = false
WHERE parent_table = 'public.stop_time_log';