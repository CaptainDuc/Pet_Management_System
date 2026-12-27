-- Read only. Single service or package, no pet chosen, 14 local days.
-- Each start belongs to one employee. Use complete contiguous slots, even on legacy shifts.
WITH RECURSIVE items AS (
 SELECT s.id,s.name,s.is_active,s.requires_veterinarian,s.duration_minutes,s.base_price,
   ARRAY(SELECT right(component_service_id::text,2) FROM service_components
         WHERE combo_service_id=s.id ORDER BY component_service_id) AS parts
 FROM services s WHERE s.id::text BETWEEN 'ca4e1000-0000-4000-8000-000000000017'
                                    AND 'ca4e1000-0000-4000-8000-000000000031'
), eligible AS (
 SELECT DISTINCT i.id,st.id employee
 FROM items i CROSS JOIN staff st JOIN users u ON u.id=st.user_id
 WHERE st.is_active AND u.status='ACTIVE' AND i.is_active AND
  (u.role='VETERINARIAN' OR EXISTS(SELECT FROM user_roles ur JOIN roles r ON r.id=ur.role_id
     WHERE ur.user_id=u.id AND r.name='VETERINARIAN')
   OR (NOT i.requires_veterinarian AND EXISTS(SELECT FROM staff_skills k WHERE k.staff_id=st.id AND k.service_id=i.id)))
), shifts AS (
 SELECT e.id,sc.id shift FROM eligible e JOIN schedules sc ON sc.staff_id=e.employee
 WHERE sc.is_available AND sc.work_date BETWEEN (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
                                         AND (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date+13
), free AS (
 SELECT t.schedule_id,t.resource_id,t.start_time AT TIME ZONE 'Asia/Ho_Chi_Minh' AS start_time,
        t.end_time AT TIME ZONE 'Asia/Ho_Chi_Minh' AS end_time FROM time_slots t
 WHERE NOT t.is_booked AND t.start_time>now() AND t.end_time>t.start_time
   AND t.schedule_id IN (SELECT shift FROM shifts)
), windows AS (
 SELECT f.*,f.start_time first_start FROM free f
 UNION ALL
 SELECT f.*,w.first_start FROM windows w JOIN free f ON f.schedule_id=w.schedule_id
   AND f.resource_id IS NOT DISTINCT FROM w.resource_id AND f.start_time=w.end_time
 WHERE f.end_time-w.first_start<=make_interval(mins=>(SELECT max(duration_minutes) FROM items))
), totals AS (
 SELECT i.*,
   (SELECT count(*) FROM staff_skills k WHERE k.service_id=i.id) AS explicit_skills,
   (SELECT count(*) FROM eligible e WHERE e.id=i.id) AS qualified,
   (SELECT count(*) FROM shifts h WHERE h.id=i.id) AS shifts,
   (SELECT count(*) FROM shifts h JOIN windows w ON w.schedule_id=h.shift
    WHERE h.id=i.id AND w.end_time-w.first_start=make_interval(mins=>i.duration_minutes)
      AND first_start::date=end_time::date
      AND ((first_start::time>='08:00' AND end_time::time<='11:30')
        OR (first_start::time>='13:00' AND end_time::time<='16:30'))) AS starts
 FROM items i
)
SELECT *, CASE WHEN NOT is_active THEN 'INACTIVE'
 WHEN base_price<0 OR duration_minutes<=0 THEN 'CONFIGURATION_ERROR'
 WHEN qualified=0 THEN 'NO_QUALIFIED_STAFF' WHEN shifts=0 THEN 'NO_SCHEDULE'
 WHEN starts=0 THEN 'NO_AVAILABLE_SLOT' ELSE 'AVAILABLE' END AS status
FROM totals ORDER BY id;
