-- Keep the service row for historical appointments. These combos already include the replacement ear service.
UPDATE services SET is_active = FALSE
WHERE id = 'ca4e1000-0000-4000-8000-000000000003';

DELETE FROM service_components old
WHERE old.component_service_id = 'ca4e1000-0000-4000-8000-000000000003'
  AND EXISTS (SELECT 1 FROM service_components replacement
              WHERE replacement.combo_service_id = old.combo_service_id
                AND replacement.component_service_id = 'ca4e1000-0000-4000-8000-000000000009');
