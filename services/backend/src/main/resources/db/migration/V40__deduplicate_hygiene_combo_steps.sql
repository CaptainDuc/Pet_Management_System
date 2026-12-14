-- Keep an owner's standalone step when its more complete version is absent.
DELETE FROM service_components old
USING service_components step
WHERE old.combo_service_id IN ('ca4e1000-0000-4000-8000-000000000015', 'ca4e1000-0000-4000-8000-000000000016')
  AND step.combo_service_id = old.combo_service_id
  AND (old.component_service_id, step.component_service_id) IN (
      ('ca4e1000-0000-4000-8000-000000000004', 'ca4e1000-0000-4000-8000-000000000010'),
      ('ca4e1000-0000-4000-8000-000000000005', 'ca4e1000-0000-4000-8000-000000000011')
  );
