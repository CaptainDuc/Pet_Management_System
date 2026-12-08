UPDATE services
SET description = substr(description, length('Giá mẫu để kiểm thử. ') + 1)
WHERE description LIKE 'Giá mẫu để kiểm thử. %';
