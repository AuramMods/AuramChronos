"""Check live hopper reads against a native replay, then score a matched timing run."""
import argparse
import json
from pathlib import Path

from chronos_compare import measured_work, verify_workshop
from chronos_switchback import ROWS
from chronos_trials import check_machine_mode, environment, pooled, reliability


def reads(shop, mode, limit):
    counters = shop['hopperContents']
    if set(counters) != {'OPEN', 'LOCKED', 'BLOCKED', 'FEEDING'}:
        raise ValueError('Missing hopper rows')
    result = {}
    for name, row in counters.items():
        calls, empty = row['calls'], row['empty']
        if (any(type(row[key]) is not int for key in ('calls', 'empty', 'checked', 'direct'))
                or not 0 < calls <= limit or not 0 <= empty <= calls
                or row['mode'] != mode or row['checked'] != (calls if mode == 'CHECK' else 0)
                or row['direct'] != (calls if mode == 'DIRECT' else 0)):
            raise ValueError(f'{name}: invalid {mode} reads: {row}')
        result[name] = dict(calls=calls, empty=empty)
    return result


def launch(root, proof):
    modes = ['off', 'apply0', 'apply0', 'off'] if proof else ['off'] + ['apply0'] * 8
    loaded, installed, options = environment(root, modes)
    lab = json.loads((root / 'lab.json').read_text())
    if installed[0] or lab['runtime'] != loaded or 'auramchronos_smoke' not in loaded:
        raise ValueError(f'{root}: expected a full standalone replay')
    order = options.pop('hopperContents').split(',')
    count, copies = (420, 2) if proof else (380, 192)
    expected = dict(site='workshop', areas='2', machines='0', villagers='0', drops='0', warmup='100',
                    stagger='true', workshop=str(copies), ticks=str(count), capture='0', settled='true')
    if proof:
        expected.update(workshopReplay='true', census='true', capture='32768', settled='false')
        schedules = [['NATIVE', 'CHECK', 'DIRECT', 'NATIVE']]
    else:
        schedules = [['NATIVE', 'NATIVE', 'DIRECT', first, second, 'NATIVE', 'NATIVE', second, first]
                     for first, second in [('NATIVE', 'DIRECT'), ('DIRECT', 'NATIVE')]]
    prefixes = [f'{index}-{mode}' for index, mode in enumerate(modes)]
    if (options != expected or order not in schedules
            or {path.name for path in root.glob('*-ticks.json')} != {f'{key}-ticks.json' for key in prefixes}):
        raise ValueError(f'{root}: wrong fixture or schedule')
    windows, samples = {}, []
    reference = previous = processors = None
    for index, prefix in enumerate(prefixes):
        def read(suffix):
            return json.loads((root / f'{prefix}-{suffix}.json').read_text())

        ticks, work, shop = read('ticks'), read('work'), read('workshop')
        if (len(ticks) != count or (previous is not None and ticks[0]['serverTick'] != previous + 101)
                or any(row['step'] != step + 100 or row['serverTick'] != ticks[0]['serverTick'] + step
                       or row['generation'] or row['travel'] or row['nearbyPlayers']
                       for step, row in enumerate(ticks))):
            raise ValueError(f'{prefix}: incomplete ticks or unexpected activity')
        previous = ticks[-1]['serverTick']
        if processors is None:
            processors = work['processors']
        if (work['processors'] != processors or work['areas'] != 2 or shop['stations'] != 2 * copies * len(ROWS)
                or any(work[key] for key in ('smelts', 'requestedGc', 'stationary', 'journeys', 'sensorCalls', 'combats'))
                or bool(shop['events']) != proof or bool(shop['costs']) != proof):
            raise ValueError(f'{prefix}: unexpected workload or instrumentation')
        if modes[index] == 'apply0':
            trace = read('trace')
            check_machine_mode(prefix, 'apply0', trace)
            if trace['dropped'] or bool(trace['spans']) != proof:
                raise ValueError(f'{prefix}: wrong trace capture')
        elif (root / f'{prefix}-trace.json').exists():
            raise ValueError(f'{prefix}: unexpected off-mode trace')
        actions = measured_work(shop)
        if set(actions) != set(ROWS) or not all(actions[key] for key in ('OPEN', 'LOCKED', 'BLOCKED', 'FEEDING', 'BREW', 'SMOKE')):
            raise ValueError(f'{prefix}: missing workshop activity')
        demand = dict(initial=shop['initial'], actions=actions, reads=reads(shop, order[index], count * copies * 2))
        if proof or index > 0:
            if reference is not None and demand != reference:
                raise ValueError(f'{prefix}: changed initial counters, actions or hopper demand')
            reference = demand
        windows[prefix] = dict(mode=order[index], **reliability(ticks))
        samples.append(ticks)
        if not index and not proof:
            windows[prefix]['coldDemand'] = demand
    result = dict(pack=lab['pack'], loaded=loaded, processors=processors, windows=windows, demand=reference)
    if proof:
        result['parity'] = verify_workshop(root, require_proof=True)
    else:
        pairs = {order[3]: [3, 8], order[4]: [4, 7], 'control': [5, 6]}
        arms = {name: pooled([samples[index] for index in pair]) for name, pair in pairs.items()}
        result.update(arms=arms, savedMs=arms['NATIVE']['owner'] - arms['DIRECT']['owner'],
                      driftMs=abs(arms['NATIVE']['owner'] - arms['control']['owner']))
    return (lab['pack'], installed, loaded, processors), result


def study(proof, timing=None):
    reference, result = launch(proof, True)
    if timing is not None:
        fixture, comparison = launch(timing, False)
        if fixture != reference:
            raise ValueError('Different pack, jars, processors or world settings')
        result['timing'] = comparison
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('proof', type=Path)
    parser.add_argument('timing', type=Path, nargs='?')
    args = parser.parse_args()
    print(json.dumps(study(args.proof, args.timing), indent=2))
