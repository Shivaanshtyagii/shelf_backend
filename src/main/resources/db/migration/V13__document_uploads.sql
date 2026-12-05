alter table assets.file add column derived_bytes bigint not null default 0 check (derived_bytes >= 0);

create table assets.document (
    id uuid primary key references assets.file on delete cascade,
    document_type text not null check (document_type in ('PDF', 'SCANNED_IMAGES')),
    upload_status text not null check (upload_status in ('INITIATED','UPLOADING','UPLOADED','PROCESSING','READY','FAILED')),
    primary_storage_key text not null unique,
    total_size_bytes bigint not null check (total_size_bytes > 0),
    multipart_upload_id text,
    page_count integer check (page_count between 1 and 200),
    sha256_checksum varchar(64),
    preview_storage_key text,
    preview_page_count integer not null default 0 check (preview_page_count between 0 and least(page_count, 5)),
    thumbnail_key text,
    error_reason text,
    updated_at timestamptz not null default now(),
    staging_expires_at timestamptz,
    attempts integer not null default 0
);
create index document_work on assets.document(upload_status, updated_at);
create index document_staging on assets.document(staging_expires_at) where staging_expires_at is not null;
create index document_checksum on assets.document(sha256_checksum);
create index listing_attachment on listings.listing(asset_id) where asset_id is not null and status <> 'ARCHIVED';

create table assets.document_input (
    document_id uuid not null references assets.document on delete cascade,
    page_number integer not null check (page_number between 1 and 200),
    storage_key text not null unique,
    mime_type text not null check (mime_type in ('application/pdf','image/jpeg','image/png','image/webp')),
    size_bytes bigint not null check (size_bytes > 0),
    sha256_checksum varchar(64),
    upload_status text not null default 'INITIATED' check (upload_status in ('INITIATED','UPLOADING','UPLOADED')),
    etag text,
    primary key (document_id, page_number)
);
create index document_input_checksum on assets.document_input(sha256_checksum);

insert into assets.document(id, document_type, upload_status, primary_storage_key, total_size_bytes)
select id, 'PDF', 'UPLOADED', storage_key, byte_size from assets.file where kind = 'PDF' and state = 'CLEAN';
