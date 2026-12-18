"""Check held-map survey geometry and compare matched inline and worker launches."""
import argparse
import json
from collections import Counter
from pathlib import Path
from statistics import mean

from chronos import verify_loaded
from chronos_compare import lab_options
from chronos_trials import pooled, reliability
from held_map import report
from map_geometry import geometry_report


def check_lane(prefix, trace, samples, ticks, proof, eligible):
    mode = prefix.split('-')[1]
    workers = int(mode[-1])
    action = mode[:-1].upper()
    lane = trace['lane']
    spans = trace['spans']
    stats = trace['stats']['SURVEY']
    if (trace['dropped'] or lane['workers'] != workers or trace['modes']['SURVEY'] != action
            or any(state != 'OFF' for site, state in trace['modes'].items() if site != 'SURVEY')
            or any(lane[key] for key in ('held', 'bytes', 'queue', 'running', 'expired', 'declined'))):
        raise ValueError(f'{prefix}: incorrect configuration, dropped spans or unfinished jobs')
    if not eligible:
        if lane['submitted'] or stats['calls'] or spans:
            raise ValueError(f'{prefix}: work on an unsupported map')
        return dict(lane=lane, stats=stats)
    reasons = stats['outcomes']
    verb = 'matched' if action == 'SHADOW' else 'reused'
    accepted = reasons.get('accepted', 0)
    late = reasons.get('late', 0)
    if (stats['calls'] != len(samples) + 4 or reasons.get(verb) != len(samples) or stats['nanos'] <= 0
            or reasons.get('inline') != (1 if workers else 4) or lane['submitted'] != (3 if workers else 0)
            or accepted + late != lane['submitted'] or not 0 <= accepted <= lane['completed'] <= lane['submitted']
            or not 0 <= lane['cancelled'] <= late or lane['highWater'] != lane['submitted']
            or not 0 <= lane['unusedCpu'] <= lane['kernelCpu'] or not late and lane['unusedCpu']
            or set(reasons) - {verb, 'accepted', 'inline', 'late'}):
        raise ValueError(f'{prefix}: unexpected work: {stats}, {lane}')
    result = dict(lane=lane, stats=stats, selected=stats['units'] - 4 * 4096)
    if not proof:
        if spans:
            raise ValueError(f'{prefix}: tracing during timing')
        return result
    if (Counter(span['reason'] for span in spans) != reasons
            or sum(span['size'] for span in spans) != stats['units']
            or sum(span['end'] - span['start'] for span in spans) != stats['nanos']
            or any(span['mode'] != action or span['site'] != 'SURVEY' for span in spans)):
        raise ValueError(f'{prefix}: trace does not account for measured work')
    for offset, (span, row, tick) in enumerate(zip(spans[4:], samples, ticks, strict=True)):
        if (span['tick'] != tick['serverTick'] or span['reason'] != verb or 'prediction' in span
                or span['lifetime'] != offset + 1 or span['slot'] != (1 if offset else 5)
                or not 0 < span['size'] <= int(span['input']) == row['geometry']['reads']):
            raise ValueError(f'{prefix}: different demand at tick {span["tick"]}')
    result['strips'] = []
    finished = {}
    for index, span in enumerate(spans[:4]):
        if (span['tick'] != ticks[0]['serverTick'] or span['input'] != 'surface-strip'
                or span['lifetime'] != 1 or span['slot'] != index + 1
                or (span['reason'] == 'inline') != (not index or not workers)
                or span['output'] != str(index) or span['size'] != 4096 or span['end'] < span['start']
                or (index and spans[index - 1]['end'] > span['start'])):
            raise ValueError(f'{prefix}: wrong strip order or use slot')
        prediction = span.get('prediction')
        if (span['reason'] == 'accepted') != bool(prediction):
            raise ValueError(f'{prefix}: missing or spurious worker answer')
        strip = dict(outcome=span['reason'], ownerNanos=span['end'] - span['start'])
        if prediction:
            worker = prediction['worker']
            if (worker not in {f'Chronos-{number + 1}' for number in range(workers)}
                    or not prediction['submitted'] == prediction['deadline'] == span['tick']
                    or not spans[0]['start'] <= prediction['queued'] <= spans[0]['end']
                    or not prediction['queued'] <= prediction['start'] < prediction['end'] <= span['end']):
                raise ValueError(f'{prefix}: invalid prediction interval')
            finished.setdefault(worker, []).append((prediction['start'], prediction['end']))
            strip.update(worker=worker, kernelNanos=prediction['end'] - prediction['start'],
                         queueNanos=prediction['start'] - prediction['queued'],
                         leadNanos=span['start'] - prediction['end'])
        result['strips'].append(strip)
    for intervals in finished.values():
        intervals.sort()
        if any(previous[1] > current[0] for previous, current in zip(intervals, intervals[1:])):
            raise ValueError(f'{prefix}: concurrent jobs on a single worker')
    for key in ('kernelNanos', 'queueNanos'):
        measured = sum(strip.get(key, 0) for strip in result['strips'])
        if measured > lane[key] or not late and measured != lane[key]:
            raise ValueError(f'{prefix}: inconsistent {key}')
    return result


def score(modes, ticks, windows):
    if (modes[:3] != ['off', 'apply0', 'apply1'] or set(modes[3:6]) != {'off', 'apply0', 'apply1'}
            or modes[6:] != ['apply0', 'apply0', *reversed(modes[3:6])]):
        raise ValueError('Expected mirrored arms and duplicate inline controls')
    arms = {modes[index]: [index, 13 - index] for index in range(3, 6)}
    arms['control'] = [6, 7]
    scores = {}
    for arm, indices in arms.items():
        stats = pooled([ticks[index] for index in indices])
        for key in ('firstCpuMs', 'subsequentCpuMs', 'cpuMs', 'wallMs', 'ownerKiB'):
            stats['map_' + key] = mean(windows[index]['map'][key] for index in indices)
        stats['firstTickOwnerMs'] = mean(ticks[index][0]['ownerCpu'] for index in indices) / 1e6
        stats['firstTickFullMs'] = mean(ticks[index][0]['vanillaTickNanos'] for index in indices) / 1e6
        stats['menuMaxMs'] = max(windows[index]['menu']['maxMs'] for index in indices)
        if arm != 'off':
            sites = [windows[index]['survey'] for index in indices]
            stats['stripOwnerWallMs'] = mean(site['stats']['nanos'] for site in sites) / 1e6
            stats['workerCpuMs'] = mean(site['lane']['kernelCpu'] for site in sites) / 1e6
            stats['accepted'] = sum(site['stats']['outcomes'].get('accepted', 0) for site in sites)
        scores[arm] = stats
    comparisons = {}
    for metric in ('map_firstCpuMs', 'map_subsequentCpuMs', 'firstTickOwnerMs', 'firstTickFullMs', 'owner', 'elapsed'):
        baseline = scores['apply0'][metric]
        comparisons[metric] = dict(inlineSaving=scores['off'][metric] - baseline,
                                   workerSaving=baseline - scores['apply1'][metric],
                                   drift=abs(baseline - scores['control'][metric]))
    return dict(arms=scores, differencesMs=comparisons)


def check(directory, references, proof):
    result = report(directory)
    launch = json.loads((directory.parent / 'run.json').read_text())
    if launch['exit_code'] or not launch['passed']:
        raise ValueError(f'{directory}: incomplete launch')
    verify_loaded(directory, launch['runtime'], launch['jars'])
    windows = result['windows']
    modes = [prefix.split('-')[1] for prefix in windows]
    options = lab_options(directory, modes)
    scales = options.pop('heldMap').split(',')
    if options['site'] != 'survey' or (int(options.pop('capture')) > 0) != proof:
        raise ValueError(f'{directory}: wrong site or capture setting')
    if proof:
        if (modes != ['off', 'shadow1', 'apply0', 'apply1', 'apply2', 'apply4', 'off', 'apply1']
                or scales != ['0'] * 7 + ['2'] or options.pop('mapProof') != 'true'
                or options.pop('mapGeometry').split(',') != ['NATIVE'] * len(modes)):
            raise ValueError('Expected a native probe with shadow, all worker counts and an unsupported scale')
    elif 'mapGeometry' in options or 'mapProof' in options or set(scales) != {'0'}:
        raise ValueError('Expected scale zero timing without geometry probes')
    result['fixture'] = dict(pack=launch['pack'], runtime=launch['runtime'], options=options)
    ticks = []
    selected = set()
    for (prefix, window), scale, mode in zip(windows.items(), scales, modes, strict=True):
        def read(suffix):
            return json.loads((directory / f'{prefix}-{suffix}.json').read_text())

        ticks.append(read('ticks'))
        window['reliability'] = reliability(ticks[-1])
        samples = read('held')['samples']
        images = [sample['colorsHash'] for sample in samples]
        native_reads, native_images, native_painted = references[scale].observation
        if images != native_images or window['map']['previews'] or window['map']['painted'] != native_painted:
            raise ValueError(f'{prefix}: image hashes or preview demand differ')
        if proof:
            geometry = [row['geometry'] for row in samples]
            reads = [row['reads'] for row in geometry]
            if (any(row['mode'] != 'NATIVE' or row['hits'] or row['conflicts'] for row in geometry)
                    or reads != native_reads
                    or (directory / f'{prefix}-geometry.bin').read_bytes() != references[scale].path.read_bytes()):
                raise ValueError(f'{prefix}: ordered positions, live quarts or pixels differ')
        if mode != 'off':
            window['survey'] = check_lane(prefix, read('trace'), samples, ticks[-1], proof, scale == '0')
            if scale == '0':
                selected.add(window['survey']['selected'])
        elif (directory / f'{prefix}-trace.json').exists():
            raise ValueError(f'{prefix}: Chronos active in off window')
    if len(selected) != 1 or not 0 < min(selected) <= sum(references['0'].observation[0]):
        raise ValueError(f'{directory}: different selection counts')
    result['selected'] = selected.pop()
    if not proof:
        result.update(score(modes, ticks, list(windows.values())))
    return result


def study(native, proof, timing=None):
    references = {}
    baseline = geometry_report(native, references, proof=True)
    if set(references) != {'0', '2'}:
        raise ValueError('Expected native references for scales 0 and 2')
    fixture = baseline['fixture']
    launch = json.loads((native.parent / 'run.json').read_text())
    verify_loaded(native, fixture['runtime'], launch['jars'])
    checked = check(proof, references, True)
    actual = checked['fixture']
    options = {key: value for key, value in fixture['options'].items() if key not in ('capture', 'site')}
    if (actual['pack'] != fixture['pack'] or actual['runtime']['auram'] != fixture['runtime']['auram']
            or actual['options'] != dict(options, site='survey')
            or checked['actionsPerWindow'] != baseline['actionsPerWindow']):
        raise ValueError('Changed pack, Core, workshop or actions from native reference')
    if timing:
        measured = check(timing, references, False)
        if any(checked[key] != measured[key] for key in ('fixture', 'actionsPerWindow', 'selected')):
            raise ValueError('Changed gameplay, artifacts or launch settings between proof and timing')
        checked = measured
    checked['geometry'] = {}
    for scale, reference in references.items():
        reads = reference.observation[0]
        checked['geometry'][scale] = dict(reference.summary, first=reads[0], reads=sum(reads))
    return checked


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('native', type=Path, help='Original map_geometry.py proof minecraft directory')
    parser.add_argument('proof', type=Path, help='Survey proof minecraft directory')
    parser.add_argument('timing', type=Path, nargs='?', help='Matched untraced timing minecraft directory')
    args = parser.parse_args()
    print(json.dumps(study(args.native, args.proof, args.timing), indent=2))
