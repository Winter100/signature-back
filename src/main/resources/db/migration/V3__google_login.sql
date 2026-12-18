alter table members
    add column google_sub varchar(255),
    alter column hash_password drop not null,
    add constraint uq_members_google_sub unique (google_sub),
    add constraint ck_members_login_method check (hash_password is not null or google_sub is not null);
