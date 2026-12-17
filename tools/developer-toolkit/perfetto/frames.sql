SELECT
  COUNT(DISTINCT frame.surface_frame_token) AS frames,
  COUNT(DISTINCT CASE WHEN frame.jank_type != 'None' THEN frame.surface_frame_token END)
    AS frames_with_jank,
  ROUND(PERCENTILE(frame.dur / 1e6, 50), 2) AS duration_p50_ms,
  ROUND(PERCENTILE(frame.dur / 1e6, 95), 2) AS duration_p95_ms,
  ROUND(MAX(frame.dur) / 1e6, 2) AS duration_max_ms
FROM actual_frame_timeline_slice AS frame
JOIN process USING (upid)
WHERE process.name = 'com.addy37.crazyshitunofficial.dev.toolkit'
  AND frame.surface_frame_token > 0 AND frame.dur > 0;
