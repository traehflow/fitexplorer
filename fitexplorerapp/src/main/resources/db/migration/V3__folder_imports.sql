CREATE TABLE activity_file_import (
    userdata_id integer NOT NULL REFERENCES userdata(id),
    sha256 varchar(64) NOT NULL,
    filename varchar(255) NOT NULL,
    imported_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (userdata_id, sha256)
);
