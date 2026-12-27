-- petcare, local development only. Use psql -X with default_transaction_read_only=on.
SELECT current_database(), current_setting('transaction_read_only'), now(), version();
SELECT version, script, installed_on, success FROM flyway_schema_history
WHERE version IN ('14','35','37','38','39','40','47') ORDER BY installed_rank;
SELECT source, model_version, ranking_mode, count(*) FROM recommendation_requests
GROUP BY 1,2,3 ORDER BY 1,2,3;
SELECT (SELECT count(*) FROM recommendation_feedback),
       (SELECT count(*) FROM recommendation_preferences),
       (SELECT count(*) FROM recommendation_options);
SELECT id, name FROM service_categories ORDER BY id;
SELECT version, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1;
SELECT count(*), count(*) FILTER (WHERE offered_rank IS NOT NULL), count(displayed_at), count(selected_at)
FROM recommendation_options;
SELECT count(*) FROM service_components;
SELECT count(*), count(breed_id), count(weight), count(date_of_birth), count(allergies)
FROM pets WHERE is_active;
SELECT count(*) FROM (SELECT lower(trim(name)) FROM services GROUP BY 1 HAVING count(*)>1) d;
SELECT right(s.id::text,4), count(b.id) FILTER (WHERE b.status='COMPLETED')
FROM services s LEFT JOIN booking_items b ON s.id=b.service_id GROUP BY s.id ORDER BY s.id;
SELECT row_to_json(x) FROM (SELECT s.id,s.category_id,s.name,s.description,s.base_price,s.duration_minutes,s.is_active,s.requires_veterinarian,
       ARRAY(SELECT component_service_id FROM service_components WHERE combo_service_id=s.id ORDER BY 1) AS components,
       (SELECT count(*) FROM booking_items WHERE service_id=s.id) AS bookings,
       (SELECT count(*) FROM staff_skills WHERE service_id=s.id) AS skills,
       (SELECT count(*) FROM recommendation_options WHERE s.id=ANY(service_ids)) AS options FROM services s ORDER BY s.id) x;
