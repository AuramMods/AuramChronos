"""Compare held-map geometry against native reads and every measured image."""
import argparse
import hashlib
import json
import struct
from pathlib import Path
from statistics import mean
from typing import NamedTuple

from chronos_compare import lab_options
from chronos_trials import pooled
from held_map import report


class Reference(NamedTuple):
    path: Path
    reuse: list[tuple[int, int]]
    summary: dict
    observation: tuple[list[int], list[int], int]


def replay(path, scale, reads):
    source = path.read_bytes()
    if len(source) != 16 * sum(reads) + 16384 * len(reads):
        raise ValueError(f'{path}: incomplete coordinate or pixel record')
    prior = {}
    slots = {}
    expected = []
    offset = 0
    same_tick = 0
    for tick, count in enumerate(reads):
        end = offset + 16 * count
        hits = conflicts = 0
        for key, quart in struct.iter_unpack('>QQ', memoryview(source)[offset:end]):
            previous = prior.get(key)
            if previous is not None:
                if previous[0] != quart:
                    raise ValueError(f'{path}: same position chose a different quart at tick {tick}')
                same_tick += previous[1] == tick
            prior[key] = quart, tick
            slot = (key >> (38 + scale)) & 127, (key >> (12 + scale)) & 127
            if slot in slots:
                if slots[slot] == key:
                    hits += 1
                else:
                    conflicts += 1
            slots[slot] = key
        expected.append((hits, conflicts))
        offset = end + 16384
    return expected, dict(unique=len(prior), sameTick=same_tick, laterTick=sum(reads) - len(prior) - same_tick,
                          sha256=hashlib.sha256(source).hexdigest())


def score(modes, windows, ticks):
    if (len({window['map']['scale'] for window in windows}) != 1
            or modes[:3] != ['NATIVE', 'MEMO', 'NATIVE'] or set(modes[3:5]) != {'NATIVE', 'MEMO'}
            or modes[5:] != ['NATIVE', 'NATIVE', *reversed(modes[3:5])]):
        raise ValueError('Expected mirrored timing windows with duplicate native controls')
    arms = {modes[3]: [3, 8], modes[4]: [4, 7], 'control': [5, 6]}
    scores = {}
    for arm, indices in arms.items():
        scores[arm] = pooled([ticks[index] for index in indices])
        scores[arm]['mapCpu'] = mean(windows[index]['map']['cpuMs'] for index in indices)
    savings = {metric: scores['NATIVE'][metric] - scores['MEMO'][metric]
               for metric in ('owner', 'elapsed', 'mapCpu')}
    return dict(timing=scores, savingsMs=savings, driftMs=abs(scores['NATIVE']['owner'] - scores['control']['owner']))


def geometry_report(directory, references, *, proof):
    result = report(directory)
    windows = result['windows']
    if any(not prefix.endswith('-off') for prefix in windows):
        raise ValueError('Expected Chronos off throughout the geometry replay')
    options = lab_options(directory, ['off'] * len(windows))
    if options.pop('mapProof', 'false').lower() != str(proof).lower():
        raise ValueError(f'{directory}: unexpected mapProof setting')
    modes = options.pop('mapGeometry').split(',')
    options.pop('heldMap')
    launch = json.loads((directory.parent / 'run.json').read_text())
    if launch['exit_code'] != 0 or not launch['passed']:
        raise ValueError(f'{directory}: incomplete launch')
    result['fixture'] = dict(pack=launch['pack'], runtime=launch['runtime'], options=options)
    ticks = []
    for (prefix, window), mode in zip(windows.items(), modes, strict=True):
        ticks.append(json.loads((directory / f'{prefix}-ticks.json').read_text()))
        samples = json.loads((directory / f'{prefix}-held.json').read_text())['samples']
        counts = [row['geometry'] for row in samples]
        scale = window['map']['scale']
        if scale == 'none' or window['map']['previews']:
            raise ValueError(f'{prefix}: expected only held map updates')
        if mode not in {'NATIVE', 'CHECK', 'MEMO'} or any(row['mode'] != mode for row in counts):
            raise ValueError(f'{prefix}: wrong geometry mode')
        reads = [row['reads'] for row in counts]
        reuse = [(row['hits'], row['conflicts']) for row in counts]
        if (not sum(reads) or any(type(value) is not int for row in counts
                                  for value in (row['reads'], row['hits'], row['conflicts']))
                or any(min(hits, conflicts, count - hits - conflicts) < 0
                       for count, (hits, conflicts) in zip(reads, reuse))):
            raise ValueError(f'{prefix}: invalid geometry counts')
        if mode == 'NATIVE' and any(hits or conflicts for hits, conflicts in reuse):
            raise ValueError(f'{prefix}: native cache activity')
        observation = reads, [row['colorsHash'] for row in samples], window['map']['painted']
        path = directory / f'{prefix}-geometry.bin'
        if scale not in references:
            if not proof or mode != 'NATIVE':
                raise ValueError(f'{prefix}: expected a native proof first for scale {scale}')
            expected, summary = replay(path, int(scale), reads)
            references[scale] = Reference(path, expected, summary, observation)
        reference = references[scale]
        if observation != reference.observation:
            raise ValueError(f'{prefix}: demand or image changed')
        if proof and path != reference.path and path.read_bytes() != reference.path.read_bytes():
            raise ValueError(f'{prefix}: different ordered positions, quarts or pixels')
        if mode != 'NATIVE' and reuse != reference.reuse:
            raise ValueError(f'{prefix}: cache differs from replay of native positions')
        hits = sum(row['hits'] for row in counts)
        misses = [row['reads'] - row['hits'] for row in counts]
        window['geometry'] = dict(mode=mode, reads=sum(reads), hits=hits,
                                  conflicts=sum(row['conflicts'] for row in counts),
                                  avoided=hits if mode == 'MEMO' else 0,
                                  firstMisses=misses[0], laterMisses=sum(misses[1:]),
                                  laterMissTicks=sum(value > 0 for value in misses[1:]),
                                  laterTravelMisses=sum(value for value, tick in zip(misses[1:], ticks[-1][1:])
                                                        if tick['travel']))
    if proof:
        for scale in references:
            seen = {row['geometry']['mode'] for row in windows.values() if row['map']['scale'] == scale}
            if seen != {'NATIVE', 'CHECK', 'MEMO'}:
                raise ValueError(f'{scale}: missing geometry comparison')
        result['proof'] = {scale: entry.summary for scale, entry in references.items()}
    else:
        result.update(score(modes, list(windows.values()), ticks))
    return result


def study(proof, timing=None):
    references = {}
    checked = geometry_report(proof, references, proof=True)
    if timing is None:
        return checked
    measured = geometry_report(timing, references, proof=False)
    if any(checked[key] != measured[key] for key in ('fixture', 'actionsPerWindow')):
        raise ValueError('Different launch, workload or machine actions between proof and timing')
    measured['proof'] = checked['proof']
    return measured


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('proof', type=Path, help='The minecraft directory with binary proof records')
    parser.add_argument('timing', type=Path, nargs='?', help='Optional matched timing minecraft directory')
    args = parser.parse_args()
    print(json.dumps(study(args.proof, args.timing), indent=2))
