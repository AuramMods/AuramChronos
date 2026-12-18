WITH sites(site, method) AS (VALUES
    ('hopper', 'world.level.block.entity.HopperBlockEntity.pushItemsTick'),
    ('pickup', 'world.level.block.entity.HopperBlockEntity.getItemsAtAndAbove'),
    ('brew', 'world.level.block.entity.BrewingStandBlockEntity.serverTick'),
    ('brewable', 'world.level.block.entity.BrewingStandBlockEntity.isBrewable'),
    ('furnace', 'world.level.block.entity.AbstractFurnaceBlockEntity.serverTick'),
    ('campfire', 'world.level.block.entity.CampfireBlockEntity.cookTick'),
    ('beacon', 'world.level.block.entity.BeaconBlockEntity.tick'),
    ('item sensor', 'world.entity.ai.sensing.NearestItemSensor.doTick'),
    ('living sensor', 'world.entity.ai.sensing.NearestLivingEntitySensor.doTick'),
    ('path', 'world.level.pathfinder.PathFinder.findPath'),
    ('poi', 'world.entity.ai.village.poi.PoiManager.getInSquare'),
    ('map update', 'world.item.MapItem.update'),
    ('new preview', 'world.item.MapItem.renderBiomePreviewMap'),
    ('selector', 'commands.arguments.selector.EntitySelector.findEntities'),
    ('entity lookup', 'world.level.entity.EntityLookup.getEntities'),
    ('spawn', 'world.level.NaturalSpawner.spawnForChunk')
), profiles AS (
    SELECT sources.id, sources.rel, sources.unit, threads.total, CAST(meta.value AS INTEGER) AS ticks
    FROM sources
    JOIN threads ON threads.source_id = sources.id AND threads.unit = sources.unit
    LEFT JOIN meta ON meta.source_id = sources.id AND meta.key = 'ticks'
    WHERE sources.status = 'ok' AND sources.kind = 'cpu' AND threads.thread = 'Server thread'
      AND ((sources.reader = 'spark' AND sources.unit = 'ms')
        OR (sources.reader = 'jfr' AND sources.unit = 'samples'))
)
SELECT profiles.id, profiles.rel, profiles.ticks, sites.site,
       CASE WHEN profiles.unit = 'ms' AND profiles.ticks > 0
            THEN ROUND(frames.total / profiles.ticks, 5) END AS inclusive_ms_per_tick,
       CASE WHEN profiles.unit = 'samples' THEN frames.total END AS inclusive_samples,
       CASE WHEN profiles.unit = 'samples' THEN profiles.total END AS thread_samples,
       CASE WHEN frames.total IS NULL THEN 'not sampled'
            WHEN profiles.unit = 'ms' AND COALESCE(profiles.ticks, 0) <= 0 THEN 'no tick count'
            ELSE 'sampled' END AS observation
FROM profiles CROSS JOIN sites
LEFT JOIN frames ON frames.source_id = profiles.id AND frames.thread = 'Server thread'
                AND frames.frame = 'net.minecraft.' || sites.method AND frames.unit = profiles.unit
ORDER BY profiles.id, frames.total DESC, sites.site;
