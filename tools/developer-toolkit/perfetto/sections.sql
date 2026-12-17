SELECT slice.name AS section, ROUND(slice.dur / 1e6, 2) AS duration_ms
FROM slice
JOIN thread_track ON thread_track.id = slice.track_id
JOIN thread USING (utid)
JOIN process USING (upid)
WHERE process.name = 'com.addy37.crazyshitunofficial.dev.toolkit'
  AND slice.name GLOB 'ShowsToolkit.*' AND slice.dur >= 0
ORDER BY slice.ts;
