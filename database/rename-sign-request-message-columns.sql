BEGIN;

ALTER TABLE sign_request RENAME COLUMN cheer_letter TO sign_inscription;
ALTER TABLE sign_request RENAME COLUMN fan_letter TO message_to_creator;

COMMIT;
