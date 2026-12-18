"""Check an integrated held-map replay. Set PYTHONPATH to the Auram scripts directory."""
import argparse
import json
from pathlib import Path
from statistics import mean

from chronos_compare import lab_options, menu_timings, visit_samples
from chronos_trials import moving_actions, pooled


def map_cost(window, scale, ticks):
    samples = window['samples']
    held = scale != 'none'
    if window['scale'] != scale or len(samples) != ticks or ticks < 2:
        raise ValueError('Wrong map or incomplete capture')
    painted = window['painted']
    if not 0 <= painted <= 128 * 128 or bool(painted) != held:
        raise ValueError('Unexpected number of painted pixels')
    for elapsed, row in enumerate(samples):
        if row['elapsed'] != elapsed or row['updates'] != int(held) or row['previews'] < 0:
            raise ValueError(f'Unexpected held-map demand at tick {elapsed}: {row}')
        if (held and not row['nanos']) or (not held and row['colorsHash']):
            raise ValueError(f'Unexpected map observation at tick {elapsed}: {row}')
        if any(row[key] < 0 or (not held and row[key]) for key in ('nanos', 'ownerCpu', 'ownerBytes')):
            raise ValueError(f'Invalid map timing at tick {elapsed}: {row}')
    return dict(scale=scale, painted=painted, finalHash=samples[-1]['colorsHash'],
                updates=sum(row['updates'] for row in samples), previews=sum(row['previews'] for row in samples),
                cpuMs=mean(row['ownerCpu'] for row in samples) / 1e6,
                wallMs=mean(row['nanos'] for row in samples) / 1e6,
                ownerKiB=mean(row['ownerBytes'] for row in samples) / 1024,
                firstCpuMs=samples[0]['ownerCpu'] / 1e6,
                subsequentCpuMs=mean(row['ownerCpu'] for row in samples[1:]) / 1e6,
                maxWallMs=max(row['nanos'] for row in samples) / 1e6)


def report(directory):
    visits = visit_samples(directory)
    options = lab_options(directory, [prefix.split('-')[1] for prefix in visits])
    scales = options['heldMap'].split(',')
    if int(options.get('mapInterval', 0)) or not set(scales) <= {'none', '0', '1', '2', '3', '4'}:
        raise ValueError('Expected held maps without synthetic previews')
    windows = {}
    reference = None
    for (prefix, (trips, opened)), scale in zip(visits.items(), scales, strict=True):
        def read(suffix):
            return json.loads((directory / f'{prefix}-{suffix}.json').read_text())

        ticks = read('ticks')
        work = moving_actions(prefix, read('work'), read('workshop'), trips, opened)
        if reference is not None and work != reference:
            raise ValueError(f'{prefix}: changed workshop actions: {work}')
        reference = work
        windows[prefix] = dict(map=map_cost(read('held'), scale, len(ticks)), server=pooled([ticks]),
                               trips=trips, menu=menu_timings(opened))
    return dict(actionsPerWindow=reference, windows=windows)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path, help='The replay minecraft directory')
    print(json.dumps(report(parser.parse_args().directory), indent=2))
