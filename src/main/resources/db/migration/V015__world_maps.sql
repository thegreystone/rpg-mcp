-- Declarative vector world, settlement and site sheets, living element history, and location facts.

CREATE TABLE world_sheet (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    campaign_id INTEGER NOT NULL REFERENCES campaign(id),
    location_id INTEGER NOT NULL REFERENCES location(id),
    scale TEXT NOT NULL CHECK(scale IN ('COUNTRY','LOCAL','SETTLEMENT','SITE')),
    unit TEXT NOT NULL CHECK(unit IN ('MILE','YARD','FOOT','KM','METER')),
    origin_location_id INTEGER REFERENCES location(id),
    origin_name TEXT NOT NULL DEFAULT '',
    extent_ft_json TEXT NOT NULL,
    title_json TEXT NOT NULL DEFAULT '{}',
    compass TEXT NOT NULL DEFAULT 'AUTO',
    scale_bar TEXT NOT NULL DEFAULT 'IN_TITLE',
    style_json TEXT NOT NULL DEFAULT '{}',
    origin_latitude REAL,
    origin_longitude REAL,
    world_radius_m REAL NOT NULL DEFAULT 6371000 CHECK(world_radius_m > 0),
    climate_json TEXT NOT NULL DEFAULT '{}',
    source_ref TEXT,
    status TEXT NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','LIVE')),
    revision INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX idx_world_sheet_live ON world_sheet(campaign_id,location_id,scale) WHERE status='LIVE';
CREATE UNIQUE INDEX idx_world_sheet_source ON world_sheet(campaign_id,source_ref) WHERE source_ref IS NOT NULL;
CREATE INDEX idx_world_sheet_campaign ON world_sheet(campaign_id,location_id);

CREATE TABLE world_element (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    campaign_id INTEGER NOT NULL REFERENCES campaign(id),
    sheet_id INTEGER NOT NULL REFERENCES world_sheet(id),
    element_key TEXT NOT NULL,
    kind TEXT NOT NULL,
    name TEXT NOT NULL DEFAULT '',
    short_name TEXT,
    geometry_form TEXT NOT NULL CHECK(geometry_form IN ('AT','VIA','PATH','PASSES','OUTLINE','BLOB','RECT','PARTS')),
    geometry_ft_json TEXT NOT NULL,
    location_id INTEGER REFERENCES location(id),
    connection_id INTEGER REFERENCES location_connection(id),
    origin TEXT NOT NULL CHECK(origin IN ('ESTABLISHED','ASSUMED','INVENTED')),
    sources_json TEXT NOT NULL DEFAULT '[]',
    rank INTEGER NOT NULL DEFAULT 3 CHECK(rank BETWEEN 1 AND 5),
    visibility TEXT NOT NULL DEFAULT 'PARTY_KNOWN' CHECK(visibility IN ('PARTY_KNOWN','GM_ONLY')),
    population INTEGER CHECK(population IS NULL OR population >= 0),
    facts_json TEXT NOT NULL DEFAULT '[]',
    label_json TEXT NOT NULL DEFAULT '{}',
    properties_json TEXT NOT NULL DEFAULT '{}',
    status TEXT NOT NULL DEFAULT 'STANDING' CHECK(status IN ('PLANNED','FOOTINGS','BUILDING','STANDING','DAMAGED','RUINED','GONE')),
    since_day INTEGER,
    until_day INTEGER,
    due_day INTEGER,
    due_label TEXT,
    character_text TEXT,
    accept_json TEXT NOT NULL DEFAULT '[]',
    revision INTEGER NOT NULL DEFAULT 0,
    UNIQUE(sheet_id,element_key)
);
CREATE INDEX idx_world_element_sheet ON world_element(sheet_id,kind);
CREATE INDEX idx_world_element_location ON world_element(campaign_id,location_id) WHERE location_id IS NOT NULL;
CREATE INDEX idx_world_element_connection ON world_element(campaign_id,connection_id) WHERE connection_id IS NOT NULL;

CREATE TABLE world_element_history (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    campaign_id INTEGER NOT NULL REFERENCES campaign(id),
    sheet_id INTEGER NOT NULL REFERENCES world_sheet(id),
    element_key TEXT NOT NULL,
    change_kind TEXT NOT NULL CHECK(change_kind IN ('CREATED','STATUS','POPULATION','UPDATED','GONE')),
    status TEXT NOT NULL CHECK(status IN ('PLANNED','FOOTINGS','BUILDING','STANDING','DAMAGED','RUINED','GONE')),
    population INTEGER CHECK(population IS NULL OR population >= 0),
    since_day INTEGER,
    until_day INTEGER,
    due_day INTEGER,
    due_label TEXT,
    replaces_key TEXT,
    extends_key TEXT,
    recorded_day INTEGER NOT NULL,
    recorded_seq INTEGER NOT NULL,
    reason TEXT
);
CREATE INDEX idx_world_element_history_sheet ON world_element_history(sheet_id,element_key,recorded_seq,id);
CREATE INDEX idx_world_element_history_day ON world_element_history(sheet_id,recorded_day,id);

CREATE TABLE location_fact (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    campaign_id INTEGER NOT NULL REFERENCES campaign(id),
    location_id INTEGER NOT NULL REFERENCES location(id),
    fact_type TEXT NOT NULL,
    target_ref TEXT NOT NULL DEFAULT '',
    fact_json TEXT NOT NULL DEFAULT '{}',
    origin TEXT NOT NULL DEFAULT 'ESTABLISHED' CHECK(origin IN ('ESTABLISHED','ASSUMED','INVENTED')),
    sources_json TEXT NOT NULL DEFAULT '[]',
    since_day INTEGER NOT NULL DEFAULT 0,
    until_day INTEGER,
    UNIQUE(location_id,fact_type,target_ref,since_day)
);
CREATE INDEX idx_location_fact_campaign ON location_fact(campaign_id,location_id);
