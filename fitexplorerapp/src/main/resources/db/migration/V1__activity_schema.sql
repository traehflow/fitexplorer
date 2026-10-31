-- Match the existing native Hibernate mappings (unquoted names fold to lowercase).
CREATE SEQUENCE IF NOT EXISTS userdata_id_seq START WITH 1 INCREMENT BY 1;
CREATE SEQUENCE IF NOT EXISTS fitactivity_id_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS userdata (
    id integer PRIMARY KEY,
    username varchar(255),
    password varchar(255),
    role varchar(255)[]
);
CREATE INDEX IF NOT EXISTS idx_username ON userdata (username);

CREATE TABLE IF NOT EXISTS fitactivity (
    id integer PRIMARY KEY,
    starttime bigint NOT NULL,
    originalfile varchar(255),
    userdata_id integer REFERENCES userdata(id),
    fitactivitytype smallint,
    activityid varchar(255),
    activityname varchar(255),
    description varchar(255),
    starttimelocal timestamp(6),
    distance double precision,
    duration double precision,
    elapsedduration double precision,
    movingduration double precision,
    elevationgain double precision,
    elevationloss double precision,
    averagespeed double precision,
    maxspeed double precision
);
CREATE INDEX IF NOT EXISTS starttime ON fitactivity (starttime);

CREATE TABLE IF NOT EXISTS fitunit (
    fitactivity_id integer NOT NULL REFERENCES fitactivity(id),
    timestamp bigint NOT NULL,
    latitude double precision,
    longitude double precision,
    altitude real,
    heartrate smallint,
    distance real,
    temperature smallint,
    PRIMARY KEY (fitactivity_id, timestamp)
);
CREATE INDEX IF NOT EXISTS idx_time ON fitunit (fitactivity_id, timestamp);

CREATE OR REPLACE VIEW heatmap AS
SELECT floor(latitude * 1000::double precision) / 1000::double precision AS latitude,
       floor(longitude * 1000::double precision) / 1000::double precision AS longitude,
       count(*) AS count
FROM fitunit
WHERE latitude IS NOT NULL AND longitude IS NOT NULL
GROUP BY floor(latitude * 1000::double precision), floor(longitude * 1000::double precision);
