SELECT thread.name AS thread, COUNT(*) AS scheduled_slices,
       ROUND(SUM(sched.dur) / 1e6, 2) AS cpu_ms
FROM sched
JOIN thread USING (utid)
JOIN process USING (upid)
WHERE process.name = 'com.addy37.crazyshitunofficial.dev.toolkit' AND sched.dur > 0
GROUP BY thread.utid
ORDER BY cpu_ms DESC
LIMIT 20;
