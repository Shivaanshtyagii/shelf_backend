alter table accounts.member
    add column photo_asset_id uuid unique references assets.file(id);
