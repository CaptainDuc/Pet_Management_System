-- Normalize only recognized names. Ambiguous legacy values need an owner choice.
UPDATE pets
SET species = CASE
    WHEN upper(btrim(species)) IN ('DOG', 'CHÓ') THEN 'DOG'
    WHEN upper(btrim(species)) IN ('CAT', 'MÈO') THEN 'CAT'
END
WHERE upper(btrim(species)) IN ('DOG', 'CHÓ', 'CAT', 'MÈO');

UPDATE breeds
SET species = CASE
    WHEN upper(btrim(species)) IN ('DOG', 'CHÓ') THEN 'DOG'
    WHEN upper(btrim(species)) IN ('CAT', 'MÈO') THEN 'CAT'
END
WHERE upper(btrim(species)) IN ('DOG', 'CHÓ', 'CAT', 'MÈO');

-- NOT VALID preserves legacy rows without guessing their species. It still
-- enforces this rule on new/updated rows; old pets can be corrected or archived.
ALTER TABLE pets ADD CONSTRAINT ck_pets_dog_cat_species
    CHECK (NOT is_active OR species IN ('DOG', 'CAT')) NOT VALID;
ALTER TABLE breeds ADD CONSTRAINT ck_breeds_dog_cat_species
    CHECK (species IN ('DOG', 'CAT')) NOT VALID;
