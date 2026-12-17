SELECT track.name AS counter, COUNT(*) AS samples,
       ROUND(MIN(counter.value) / 1048576., 2) AS min_mib,
       ROUND(AVG(counter.value) / 1048576., 2) AS mean_mib,
       ROUND(MAX(counter.value) / 1048576., 2) AS peak_mib
FROM counter
JOIN process_counter_track AS track ON track.id = counter.track_id
JOIN process USING (upid)
WHERE process.name = 'com.addy37.crazyshitunofficial.dev.toolkit'
  AND track.name GLOB 'mem.*'
GROUP BY track.name
ORDER BY track.name;
