// stage.sc: makes Carpet fake players ("actors") move and look around like real players, for
// videos, tests or a livelier world. Needs Carpet (https://github.com/gnembon/fabric-carpet), 26.1+.
//
// Install: copy stage.sc and the folder stage.data to <world>/scripts/, then `/script load stage`.
//
// Chat / command blocks:
//   /stage walk_to <actor> <x y z> [walk|sprint|sneak]   go there, stops within ~0.6 blocks
//   /stage turn_to <actor> <x y z> <ticks>               look at a point within <ticks>, then keep aiming at it
//   /stage face <actor> <other> <ticks>                  look at another player or a poi within <ticks>, then hang out
//   /stage follow <actor> <other> <distance>             keep about <distance> blocks behind <other>
//   /stage idle <actor>                                  hang out where they are
//   /stage gesture <actor> <crouch|jump|nod|shake|punch> one gesture, on top of whatever they are doing
//   /stage type <actor> <text>                           stand still as long as typing takes, then say it
//   /stage say <actor> <text>                            fake chat line "<Actor> text" to real players, at once
//   /stage stop <actor>                                  cancel everything, release all keys, stand frozen
//   /stage take <number>                                 same number, same performance; another number, a new one
//   /stage poi <name> <x y z> [size]                     something worth looking at, reaching <size> blocks around there
//   /stage forget <name>                                 no longer worth looking at
//   /stage status                                        list running actions
//
// Datapack functions are parsed before this app registers /stage, so they must call the same
// helpers through /script, which is always there:
//   script in stage run walk_to('Steve', [1.5, -60, -1.2], 'sprint')
//   script in stage run face('Steve', 'Alex', 15)
//   script in stage run gesture('Steve', 'nod')
//   script in stage run add_poi('house', [7, -57, 0], 3)
//
// Each actor runs one action at a time; starting a new one replaces the current one, and when one ends
// the actor idles: looks around, fidgets and steps about, up to a block or so from where they were. Only
// cues to look, idle or type wait for a walk_to to arrive first. Actions on an actor that has not
// finished spawning yet wait for it (up to 10 s).
// Everything runs in the overworld. Results go to the server log with a "[stage]" prefix.
//
// Points of interest: actors look at them by themselves while they hang out and glance at them in passing,
// more readily the first time. They need to be in sight, and the bigger ones are noticed from further off.
//
// Actors find their own way: around things, up steps and stairs, through doors and gates that open by
// hand, and ashore when they fall into water. They do not climb ladders, cross water or jump over gaps.
// The height of a target counts, so upstairs and downstairs are different places; without a floor at
// that height any floor will do. Where no way leads, they go as near as they get and the log says so.
//
// How it works: real players do not turn smoothly. They move the mouse in short strokes and hold the
// view still in between, run where they look, and correct with the strafe keys. Actors do the same
// with strokes and key presses recorded from real players (stage.data/human.json, from OpenAI's VPT
// contractor recordings, MIT). Whenever a stroke ends, the next one is picked from moments when a
// real player was looking about as far off their goal as the actor is now.

__config() -> {
    'scope' -> 'global',
    'stay_loaded' -> true,
    'commands' -> {
        '' -> 'help',
        'help' -> 'help',
        'walk_to <actor> <target>' -> _(actor, target) -> walk_to(actor, target, 'walk'),
        'walk_to <actor> <target> <gait>' -> 'walk_to',
        'turn_to <actor> <target> <ticks>' -> 'turn_to',
        'face <actor> <other> <ticks>' -> 'face',
        'follow <actor> <other> <distance>' -> 'follow',
        'idle <actor>' -> 'idle',
        'gesture <actor> <gesture>' -> 'gesture',
        'type <actor> <line>' -> 'type_line',
        'say <actor> <line>' -> 'say',
        'stop <actor>' -> 'stop',
        'take <number>' -> 'take',
        'poi <poi> <target>' -> _(name, target) -> add_poi(name, target, 1),
        'poi <poi> <target> <size>' -> 'add_poi',
        'forget <poi>' -> 'forget',
        'status' -> 'status',
    },
    'arguments' -> {
        'actor' -> {'type' -> 'term', 'suggester' -> _(args) -> _player_names()},
        'other' -> {'type' -> 'term', 'suggester' -> _(args) -> [..._player_names(), ...keys(global_pois)]},
        'poi' -> {'type' -> 'term', 'suggester' -> _(args) -> keys(global_pois)},
        'size' -> {'type' -> 'float', 'min' -> 0, 'max' -> 32, 'suggest' -> [1, 3]},
        'target' -> {'type' -> 'location'},
        'gait' -> {'type' -> 'term', 'options' -> ['walk', 'sprint', 'sneak']},
        'gesture' -> {'type' -> 'term', 'options' -> ['crouch', 'jump', 'nod', 'shake', 'punch']},
        'ticks' -> {'type' -> 'int', 'min' -> 1, 'max' -> 1200, 'suggest' -> [20]},
        'distance' -> {'type' -> 'float', 'min' -> 0.5, 'max' -> 64, 'suggest' -> [2.5]},
        'number' -> {'type' -> 'int', 'suggest' -> [1]},
        'line' -> {'type' -> 'text'},
    },
};

// Tuning. Walking moves ~0.22 blocks/tick, sprinting ~0.28.
global_coast = 1.2;             // ground friction: coasting distance ~= 1.2 x speed per tick
global_miss = 0.45;             // step closer after stopping further than this from the mark
global_purpose = 13;            // how much to avoid recordings that stray sideways, per block per tick
global_calm = 0.05;             // how much to prefer long recordings, per tick: few long ones were complete
global_lean = 12;               // how far they lean off the straight line in the open, in degrees
global_contrast = 1;            // how much their temperaments differ: at 0 they all move alike
global_glances = 0.25;          // how readily travelling actors glance at someone they pass
global_wander = 0.2;            // how readily they look away from someone while hanging out
global_curious = 0.6;           // how readily they look at a point of interest they have not looked at yet
global_familiar = 0.15;         // the same once they have, in company or on the way; alone they do so more often
global_errand = 24;             // on walks shorter than this they go straight there, without looking around
global_attention = 200;         // ticks they stay with what they were told to look at before they get restless
global_approach = 6;            // this close to the mark, aim for it instead of looking around
global_wait_for_actor = 200;    // ticks an action waits for its actor to appear
global_search = 400;            // blocks looked at per tick while finding a way, about 15 ms

global_tasks = {};              // actor -> what they are doing
global_bodies = {};             // actor -> mouse and keyboard state
global_pois = {};               // name -> [x, y, z, size]
global_take = 1;               // the same take number gives the same performance
global_next_id = 0;
global_cells = global_search;

// ---------------------------------------------------------------------------------------------
// Recorded motion

global_human = read_file('human', 'json');
global_missing = 'scripts/stage.data/human.json is missing: copy the stage.data folder next to stage.sc';
if(global_human == null,
    logger('error', '[stage] ' + global_missing));
global_unit = global_human:'unit';
global_travel = {};             // view offset / 6 degrees -> [[recording, 1 or -1 when mirrored], ...]
global_small = [];              // idle recordings that barely move the view
global_steady = [];             // the ones among those where it never moves far in between either
global_aside = [];              // idle recordings that glance at something else, not too far off

_bin(offset) -> floor(offset / 6 + 0.5);

_index_recordings() -> (
    for(global_human:'travel',
        rec = _;
        for([1, -1],
            bin = _bin(rec:0 * _);
            if(!has(global_travel, bin), global_travel:bin = []);
            global_travel:bin += [rec, _]
        )
    );
    for(global_human:'idle',
        net = global_unit * sqrt(_sum(_:1) ^ 2 + _sum(_:2) ^ 2);
        [yaw, pitch, far, tilts] = [0, 0, 0, _:2];
        for(_:1, yaw += _; pitch += tilts:_i; far = max(far, sqrt(yaw ^ 2 + pitch ^ 2) * global_unit));
        if(net < 4 && far < 5, global_steady += _);
        if(net < 4, global_small += _, net > 12 && net < 50, global_aside += _)
    )
);
_sum(values) -> reduce(values, _a + _, 0);
_index_recordings();

// ---------------------------------------------------------------------------------------------
// Public helpers (also callable with /script in stage run ...)

help() -> (
    print('stage: walk_to <actor> <x y z> [walk|sprint|sneak], turn_to <actor> <x y z> <ticks>, '
        + 'face <actor> <other> <ticks>, follow <actor> <other> <distance>, idle <actor>, '
        + 'gesture <actor> <crouch|jump|nod|shake|punch>, type <actor> <text>, say <actor> <text>, '
        + 'stop <actor>, take <number>, poi <name> <x y z> [size], forget <name>, status');
    null
);

walk_to(actor, target, gait) -> (
    if(gait != 'walk' && gait != 'sprint' && gait != 'sneak',
        throw('stage: gait must be walk, sprint or sneak, not ' + gait));
    _start(actor, {'kind' -> 'walk', 'target' -> target, 'gait' -> gait, 'phase' -> 'go', 'jumps' -> 0, 'stuck' -> 0, 'lost' -> 0, 'fixes' -> 0});
    null
);

turn_to(actor, target, ticks) -> (
    _start(actor, {'kind' -> 'turn', 'target' -> target, 'other' -> null, 'ticks' -> max(1, ticks)});
    null
);

face(actor, other, ticks) -> (
    _start(actor, {'kind' -> 'turn', 'target' -> null, 'other' -> other, 'ticks' -> max(1, ticks)});
    null
);

follow(actor, other, distance) -> (
    _start(actor, {'kind' -> 'follow', 'other' -> other, 'distance' -> distance, 'gait' -> 'walk', 'moving' -> false,
        'narrow' -> 0, 'tracked' -> -1, 'alert' -> 0, 'last' -> [0, 0], 'jumps' -> 0, 'stuck' -> 0});
    null
);

idle(actor) -> (
    _start(actor, _idling(null, null, false));
    null
);

gesture(actor, name) -> (
    p = player(actor);
    if(p == null, throw('stage: no player called ' + actor));
    if(global_human == null, throw('stage: ' + global_missing));
    _gesture(p, _body(actor, p), name);
    null
);

type_line(actor, line) -> (
    task = _idling(null, null, false);
    // Around 7 characters a second, plus finding the chat key.
    task:'typing' = 8 + floor(length(line) * 2.8);
    task:'line' = line;
    _start(actor, task);
    null
);

say(actor, line) -> (
    p = player(actor);
    name = if(p, query(p, 'name'), actor);
    print(filter(player('all'), query(_, 'player_type') != 'fake'), '<' + name + '> ' + line);
    null
);

stop(actor) -> (
    delete(global_tasks, actor);
    delete(global_bodies, actor);
    _cmd(actor, 'stop');
    null
);

take(number) -> (
    global_take = number;
    for(keys(global_bodies), _cmd(_, 'stop'));
    global_bodies = {};
    null
);

add_poi(name, target, size) -> (
    global_pois:name = [...target, max(0, size)];
    null
);

forget(name) -> (
    delete(global_pois, name);
    null
);

status() -> (
    if(length(global_tasks) == 0, print('stage: no running actions'));
    for(keys(global_tasks), print('stage: ' + _ + ' ' + global_tasks:_:'kind'));
    for(keys(global_pois), print('stage: poi ' + _ + ' at ' + slice(global_pois:_, 0, 3) + ', size ' + global_pois:_:3));
    null
);

// ---------------------------------------------------------------------------------------------
// Tick loop

__on_tick() -> (
    // Everybody who is looking for a way shares what one tick can take.
    searching = length(filter(values(global_tasks), _:'search' != null));
    global_cells = floor(global_search / max(1, searching));
    for(keys(global_tasks), _tick_task(_))
);

__on_close() -> for(keys(global_tasks), _cmd(_, 'stop'));

_start(actor, task) -> (
    if(global_human == null, throw('stage: ' + global_missing));
    global_next_id += 1;
    task:'id' = global_next_id;
    task:'missing' = 0;
    task:'t' = 0;
    now = global_tasks:actor;
    // Cues to look or talk wait until a walk is over: takes vary, and nobody should stop short.
    if(now != null && now:'kind' == 'walk' && !now:'over' && (task:'kind' == 'turn' || task:'kind' == 'idle'),
        now:'then' = task,
        global_tasks:actor = task
    )
);

_idling(focus, other, attentive) -> {
    'kind' -> 'idle', 'target' -> focus, 'other' -> other, 'attentive' -> attentive, 'typing' -> 0
};

_tick_task(actor) -> (
    task = global_tasks:actor;
    p = player(actor);
    if(p == null,
        task:'missing' += 1;
        if(task:'missing' > global_wait_for_actor,
            logger('warn', '[stage] ' + actor + ' never appeared, dropping ' + task:'kind');
            delete(global_tasks, actor)
        );
        return()
    );
    b = _body(actor, p);
    _feel(p, b);
    task:'t' += 1;
    // The last action may have left a step half done.
    if(task:'t' == 1, b:'queue' = filter(b:'queue', _:1 != 'keys'); b:'gaze' = null);
    if(b:'v' > 0.9,
        // Teleported: forget the way there, and the place they were hanging out at.
        b:'vx' = 0; b:'vz' = 0; b:'v' = 0;
        task:'phase' = 'go';
        for(['route', 'search', 'home'], delete(task, _))
    );
    kind = task:'kind';
    next = if(
        kind == 'walk', _tick_walk(p, b, task),
        kind == 'follow', _tick_follow(p, b, task),
        kind == 'turn', _tick_turn(p, b, task),
        _tick_idle(p, b, task)
    );
    _mouse(p, b);
    _hands(p, b);
    // A newer command may have replaced this task during the tick: only move on from our own.
    if(next != null && global_tasks:actor:'id' == task:'id',
        task:'over' = true;
        _start(actor, if(task:'then' != null, task:'then', next)))
);

// ---------------------------------------------------------------------------------------------
// Bodies: one mouse and one keyboard per actor

_body(actor, p) -> (
    b = global_bodies:actor;
    if(b == null || b:'entity' != query(p, 'id'),
        own = global_take * 1000 + reduce(split('', lower(actor)), (_a * 31 + global_letters:_) % 100000, 7);
        reset_seed(own);
        b = {
            'actor' -> actor, 'entity' -> query(p, 'id'), 'seed' -> own,
            'yaw' -> query(p, 'yaw'), 'pitch' -> query(p, 'pitch'),
            'path' -> [], 'at' -> 0, 'rest' -> 0,           // mouse: movement per tick, then ticks at rest
            'strafe' -> [],                                 // recorded strafe key per tick of that movement
            'w' -> 0, 'a' -> 0, 'sprint' -> false, 'sneak' -> false, 'space' -> 0, 'duck' -> false,
            'queue' -> [], 'glanced' -> -1000, 'dodged' -> -1000, 'careful' -> 0, 'lean' -> 0, 'tick' -> 0,
            'seen' -> {}, 'gaze' -> null,                   // points of interest: looked at when, looking at now
            'pos' -> query(p, 'pos'), 'vx' -> 0, 'vz' -> 0, 'v' -> 0
        };
        b:'rest' = floor(rand(5, own));
        b:'energy' = 0.75 + rand(0.5, own);
        // People differ: at 0 they hardly touch the mouse on the way, at 1 they never hold it still.
        b:'temper' = 0.5 + global_contrast * (rand(1, own) - 0.5);
        global_bodies:actor = b
    );
    b
);

global_letters = {};
for(split('', 'abcdefghijklmnopqrstuvwxyz0123456789_'), global_letters:_ = _i + 1);

_rnd(b) -> rand(1, b:'seed');
_between(b, low, high) -> low + rand(high - low, b:'seed');
_gauss(b) -> 2 * (_rnd(b) + _rnd(b) + _rnd(b) - 1.5);
_pick(b, list) -> list:floor(rand(length(list), b:'seed'));

// Speed since the last tick, and view changes made by others (/tp, /player ... look).
_feel(p, b) -> (
    [x, y, z] = query(p, 'pos');
    [lx, ly, lz] = b:'pos';
    b:'vx' = x - lx;
    b:'vz' = z - lz;
    b:'v' = sqrt(b:'vx' ^ 2 + b:'vz' ^ 2);
    b:'pos' = [x, y, z];
    b:'tick' += 1;
    if(abs(_wrap(query(p, 'yaw') - b:'yaw')) > 0.5 || abs(query(p, 'pitch') - b:'pitch') > 0.5,
        b:'yaw' = query(p, 'yaw');
        b:'pitch' = query(p, 'pitch');
        _still(b, 2)
    )
);

// Mouse: plays one tick of the current movement, or rests.
_mouse(p, b) -> (
    if(b:'at' < length(b:'path'),
        [dyaw, dpitch] = b:'path':(b:'at');
        b:'yaw' = _wrap(b:'yaw' + dyaw);
        b:'pitch' = max(-89, min(89, b:'pitch' + dpitch));
        if(dyaw != 0 || dpitch != 0, _look(p, b))
    );
    b:'at' += 1
);
_mouse_done(b) -> b:'at' >= length(b:'path') + b:'rest';
_still(b, ticks) -> _move_mouse(b, [], ticks, []);
_move_mouse(b, path, rest, strafe) -> (
    // A mouse only moves in whole steps.
    [yaw, pitch, yaw_steps, pitch_steps] = [0, 0, 0, 0];
    b:'path' = map(path,
        yaw += _:0;
        pitch += _:1;
        step = [round(yaw / global_unit) - yaw_steps, round(pitch / global_unit) - pitch_steps];
        yaw_steps += step:0;
        pitch_steps += step:1;
        [step:0 * global_unit, step:1 * global_unit]
    );
    b:'rest' = rest;
    b:'strafe' = strafe;
    b:'at' = 0
);

// Turns the actor with `/player <name> look at <point>`, a point 10 blocks away along yaw/pitch.
// Not `/player <name> look <yaw> <pitch>`: Carpet 26.1 applies those two angles swapped.
// The point always has decimals, so Minecraft does not snap it to a block centre.
_look(p, b) -> (
    [x, y, z] = query(p, 'pos');
    yaw = b:'yaw';
    pitch = b:'pitch';
    ey = y + query(p, 'eye_height');
    h = 10 * cos(pitch);
    _cmd(b:'actor', str('look at %.5f %.5f %.5f', x - h * sin(yaw), ey - 10 * sin(pitch), z + h * cos(yaw)));
    modify(p, 'head_yaw', yaw)
);

// Keyboard: w is 1 (W), -1 (S) or 0, a is 1 (A), -1 (D) or 0. Only sends what changed.
_keys(b, w, a, sprint, sneak) -> (
    if(b:'duck', sprint = false; sneak = true);
    if(w == b:'w' && a == b:'a' && sprint == b:'sprint' && sneak == b:'sneak', return());
    actor = b:'actor';
    // Carpet can only release all movement keys at once: do that, then press the remaining ones again.
    if((w == 0 && b:'w' != 0) || (a == 0 && b:'a' != 0),
        _cmd(actor, 'move');
        b:'w' = 0; b:'a' = 0; b:'sprint' = false; b:'sneak' = false
    );
    if(w != b:'w', _cmd(actor, if(w > 0, 'move forward', 'move backward')));
    if(a != b:'a', _cmd(actor, if(a > 0, 'move left', 'move right')));
    if(sprint != b:'sprint', _cmd(actor, if(sprint, 'sprint', 'unsprint')));
    if(sneak != b:'sneak', _cmd(actor, if(sneak, 'sneak', 'unsneak')));
    b:'w' = w; b:'a' = a; b:'sprint' = sprint; b:'sneak' = sneak
);

// Space bar: held for some ticks, which gives one jump or a chain of them.
_space(b, ticks) -> (
    _cmd(b:'actor', if(ticks > 8, 'jump continuous', 'jump once'));
    b:'space' = if(ticks > 8, ticks, 0)
);

// Works off the queue of small actions [ticks to wait first, what, details].
_hands(p, b) -> (
    if(b:'space' > 0,
        b:'space' += -1;
        // Let go in the air. `jump once` would open an elytra there, a far-off interval does nothing.
        if(b:'space' == 0, if(query(p, 'on_ground'), b:'space' = 1, _cmd(b:'actor', 'jump interval 1000000')))
    );
    queue = b:'queue';
    if(length(queue) == 0, return());
    item = queue:0;
    if(item:0 > 0, item:0 += -1; return());
    delete(queue, 0);
    [wait, what, detail] = item;
    if(
        what == 'keys', _keys(b, detail:0, detail:1, false, false),
        what == 'duck', b:'duck' = detail; _keys(b, b:'w', b:'a', b:'sprint', false),
        what == 'jump', _space(b, 1),
        what == 'swing', modify(p, 'swing'),
        what == 'slot', modify(p, 'selected_slot', detail),
        what == 'mouse', _move_mouse(b, detail, 1, [])
    )
);

// ---------------------------------------------------------------------------------------------
// Mouse movements

// A recorded stroke of about this size, turned and scaled to go from here by (dyaw, dpitch).
_stroke(b, dyaw, dpitch) -> (
    net = sqrt(dyaw ^ 2 + dpitch ^ 2);
    if(net < 0.1, return([]));
    shapes = global_human:'flicks';
    [low, high] = [0, length(shapes) - 1];
    while(low < high, 12,
        middle = floor((low + high) / 2);
        if(shapes:middle:0 < net, low = middle + 1, high = middle)
    );
    shape = shapes:max(0, min(length(shapes) - 1, low + floor(_between(b, -14, 15))));
    side = if(_rnd(b) < 0.5, 0.001, -0.001);
    map(shape:1, along = _ / 1000; across = shape:2:_i * side;
        [along * dyaw - across * dpitch, along * dpitch + across * dyaw])
);

// Aims at an angle like a person: a quick stroke that lands a bit off, then a small correction.
_aim_mouse(b, yaw, pitch, error) -> (
    dyaw = _wrap(yaw - b:'yaw') + error * _gauss(b);
    dpitch = pitch - b:'pitch' + error * 0.7 * _gauss(b);
    if(sqrt(dyaw ^ 2 + dpitch ^ 2) < 14, return(_stroke(b, dyaw, dpitch)));
    part = _between(b, 0.84, 1.05);
    first = _stroke(b, dyaw * part, dpitch * _between(b, 0.7, 1.1));
    done = [_sum(map(first, _:0)), _sum(map(first, _:1))];
    path = first;
    loop(floor(_between(b, 1, 5)), path += [0, 0]);
    for(_stroke(b, dyaw - done:0, dpitch - done:1), path += _);
    path
);

// Speeds a movement up so it fits into this many ticks.
_fit(path, ticks) -> (
    n = length(path);
    if(n <= ticks, return(path));
    fitted = map(range(ticks), [0, 0]);
    for(path, slot = floor(_i * ticks / n); fitted:slot = [fitted:slot:0 + _:0, fitted:slot:1 + _:1]);
    fitted
);

// Plays what a real player did next when their view was this far off their goal. Leaves out what would
// end more than `stray` degrees off it (null: anything goes).
_play_travel(p, b, heading, goal_d, stray) -> (
    offset = _wrap(b:'yaw' - heading);
    bin = _bin(offset);
    best = null;
    best_cost = 1000;
    loop(24,
        list = global_travel:(bin + floor(_between(b, -1, 2)));
        if(list != null,
            [rec, side] = _pick(b, list);
            starts = _strafe_at(rec, side, 0);
            ticks = length(rec:2) + rec:4;
            cost = abs(rec:0 * side - offset) / 6 + abs(rec:1 - b:'pitch') / 8 + if(starts == b:'a', 0, 2.5)
                + global_purpose * rec:7 / ticks - global_calm * ticks + _rnd(b) * 0.8;
            if(cost < best_cost && (stray == null || abs(offset + _sum(rec:2) * global_unit * side) < stray),
                best = [rec, side];
                best_cost = cost)
        )
    );
    if(best == null, return(false));
    [rec, side] = best;
    path = map(rec:2, [_ * global_unit * side, rec:3:_i * global_unit]);
    // Never wander into a wall or off a ledge.
    way = b:'yaw' + _sum(rec:2) * global_unit * side;
    reach = min(goal_d, 1.5 + max(0.2, b:'v') * (length(path) + rec:4));
    [x, y, z] = b:'pos';
    if(!_clear(x, y, z, x - reach * sin(way), z + reach * cos(way), 0.35), return(false));
    _move_mouse(b, path, rec:4, map(range(length(path) + rec:4), _strafe_at(rec, side, _)));
    true
);

// 1 when the recorded player held A at that tick, -1 for D.
_strafe_at(rec, side, t) -> (
    held = if(
        first(rec:5, _:0 <= t && t < _:0 + _:1) != null, 1,
        first(rec:6, _:0 <= t && t < _:0 + _:1) != null, -1,
        0
    );
    held * side
);

// ---------------------------------------------------------------------------------------------
// Travelling

_tick_walk(p, b, task) -> (
    [x, y, z] = b:'pos';
    [tx, ty, tz] = task:'target';
    d = _dist(x, z, tx, tz);
    if(!has(task, 'short'), task:'short' = d < global_errand);
    if(task:'phase' == 'stop', return(_tick_stop(p, b, task, d)));

    // Let go of the keys when coasting from here ends up at the mark, or as near as it gets.
    [ex, ez] = [tx - x - b:'vx' * global_coast, tz - z - b:'vz' * global_coast];
    past = d < 1.2 && ex * b:'vx' + ez * b:'vz' <= 0;
    climb = d < 4 && _above(x, y, z, tx, tz);
    storey = _floor(tx, ty, tz);
    elsewhere = storey != null && abs(y - storey) > 1.6;
    // No sprinting onto a mark that is higher or lower than the ground here.
    task:'slow' = d < 4 && _floor(tx, y, tz) != floor(y + 0.5);
    if(!elsewhere && (d < 0.3 || (task:'going' && d < 3 && b:'v' > 0.03 && !climb && (past || sqrt(ex ^ 2 + ez ^ 2) < 0.12))),
        _keys(b, 0, 0, false, false);
        task:'phase' = 'stop';
        task:'since' = 0;
        return(null)
    );
    _mind_water(p, task, x, y, z);
    if(task:'partly' && length(task:'route') < 2, task:'lost' += 1; delete(task, 'route'));
    if(!_find_way(p, b, task, task:'target', task:'strayed'), return(null));
    [gx, gz, last, level] = _next_point(b, task, tx, tz);
    // Off the route far enough to lose sight of the next point? Then plan again from here.
    task:'strayed' = b:'tick' % 20 == 0 && !task:'wet' && query(p, 'on_ground') && !_leads_to(x, y, z, gx, gz, 0.3, level);
    _travel(p, b, task, gx, gz, if(last, d, _dist(x, z, gx, gz)), last);
    if(task:'stuck' > 30,
        // No headway: look for another way from here, a few times at most.
        _keys(b, 0, 0, false, false);
        task:'stuck' = 0;
        task:'lost' += 1;
        if(task:'lost' < 6, delete(task, 'route'); return(null));
        logger('warn', str('[stage] %s is blocked at %.2f %.2f %.2f, %.2f blocks from target', query(p, 'name'), x, y, z, d));
        return(_idling(null, null, false))
    );
    null
);

_tick_stop(p, b, task, d) -> (
    task:'since' += 1;
    if(length(b:'queue') > 0 || (b:'v' > 0.01 && task:'since' < 25), return(null));
    if(d > global_miss && task:'fixes' < 3,
        // Too far off: tap a key or two towards the mark, after a moment to notice.
        task:'fixes' += 1;
        [x, y, z] = b:'pos';
        [tx, ty, tz] = task:'target';
        if(d > 2 || _above(x, y, z, tx, tz), task:'phase' = 'go', _step_towards(b, task:'target', floor(_between(b, 2, 7))));
        return(null)
    );
    [x, y, z] = b:'pos';
    logger('info', str('[stage] %s arrived at %.2f %.2f %.2f, %.2f blocks from target, %d ticks, %d jumps',
        query(p, 'name'), x, y, z, d, task:'t', task:'jumps'));
    _idling(null, null, false)
);

// Followers go where their leader went: the leader's steps are added to the route, until the way to the
// leader is clear. They look for a way of their own only where that does not work out.
_track(p, b, task, o) -> (
    if(!has(task, 'route') || task:'search' != null, task:'step' = null; return());
    [ox, oy, oz] = query(o, 'pos');
    if(b:'tick' % 3 == 0 && length(task:'route') > 0 && query(p, 'on_ground'),
        [x, y, z] = b:'pos';
        if(_leads_to(x, y, z, ox, oz, 1.2, _floor(ox, oy, oz)), task:'route' = [])
    );
    far = if(task:'step' == null, 1, _dist(ox, oz, task:'step':0, task:'step':1));
    if(
        far > 5, delete(task, 'route'); task:'step' = null,   // teleported
        far >= 1 && query(o, 'on_ground'),
            task:'step' = [ox, oz];
            level = _floor(ox, oy, oz);
            if(level != null,
                // Back where they were before: no need to run that loop, too.
                loop_at = first(range(length(task:'route')), [cx, cy, cz] = task:'route':_; cy == level && _dist(ox, oz, cx, cz) < 0.8);
                if(loop_at != null, task:'route' = slice(task:'route', 0, loop_at));
                task:'route' += [ox, level, oz]
            )
    )
);

_tick_follow(p, b, task) -> (
    o = player(task:'other');
    if(o == null, _keys(b, 0, 0, false, false); return(null));
    [x, y, z] = b:'pos';
    [ox, oy, oz] = query(o, 'pos');
    gap = _dist(x, z, ox, oz) - b:'v' * global_coast - task:'distance';
    _track(p, b, task, o);
    if(!task:'moving' && gap > 1.2, task:'moving' = true; task:'going' = null);
    if(task:'moving' && gap < 0.2,
        task:'moving' = false;
        _keys(b, 0, 0, false, false)
    );
    if(_dist(ox, oz, task:'last':0, task:'last':1) > 0.03, task:'alert' = b:'tick' + 15);
    task:'last' = [ox, oz];
    if(task:'moving',
        task:'gait' = if(gap > 3.5, 'sprint', gap < 1.5, 'walk', task:'gait');
        _mind_water(p, task, x, y, z);
        if(!_find_way(p, b, task, [ox, oy, oz], task:'strayed'), return(null));
        [gx, gz, last, level] = _next_point(b, task, ox, oz);
        // Pushed or fallen off that way: look for another one.
        task:'strayed' = b:'tick' % 20 == 0 && !task:'wet' && query(p, 'on_ground')
            && !_leads_to(x, y, z, gx, gz, 0.3, if(last, _floor(ox, oy, oz), level));
        _travel(p, b, task, gx, gz, if(last, gap + task:'distance', _dist(x, z, gx, gz)), false),
        // Standing, they still keep an eye on a leader who moves.
        [yaw, pitch] = _aim(p, _face_of(o));
        if(b:'tick' < task:'alert' || (task:'tracked' == b:'tick' - 1 && abs(_wrap(yaw - b:'yaw')) > 4),
            _track_view(b, task, yaw, pitch),
            _watch(p, b, task)
        )
    );
    null
);

// True when (tx, tz) nearby is up a step or more.
_above(x, y, z, tx, tz) -> (level = _floor(tx, y, tz); level == null || level > floor(y + 0.5));

// Fell into water: swim straight on, and plan again once ashore.
_mind_water(p, task, x, y, z) -> (
    wet = liquid([floor(x), floor(y + 0.2), floor(z)]) || (task:'wet' && !query(p, 'on_ground'));
    if(
        wet, task:'route' = []; task:'search' = null,
        task:'wet', delete(task, 'route')
    );
    task:'wet' = wet
);

// One tick of running towards (tx, tz), d blocks away. `mark` is true when it has to end exactly there.
_travel(p, b, task, tx, tz, d, mark) -> (
    [x, y, z] = b:'pos';
    heading = atan2(x - tx, tz - z);
    off = _wrap(b:'yaw' - heading);
    if(task:'going' == null,
        // Setting off: a moment to react, then W goes down while the view is still swinging round.
        task:'going' = b:'w' == 1;
        task:'delay' = floor(_between(b, 0, 7));
        task:'lead' = _between(b, 12, 55);
        task:'sprint_after' = floor(_between(b, 0, 9));
        task:'run' = 0;
        if(b:'w' != 1, _keys(b, 0, 0, false, false));
        _still(b, task:'delay')
    );

    // Along a planned way, dropping further than the next point needs is falling off it.
    low = if(length(task:'route') > 0, min(floor(y + 0.5), task:'route':0:1) - 1, -1000);
    escort = task:'kind' == 'follow';
    ahead = if(task:'going' && !task:'wet' && query(p, 'on_ground'), _ahead(b, x, y, z, d, low, if(escort, heading, b:'yaw')), null);
    if(ahead != null, task:'narrow' = b:'tick' + if(ahead == 'edge', 15, 8));
    if(
        escort && task:'door' == null, _watch_leader(p, b, task, heading),
        // Running at something while looking elsewhere: look where to go, now.
        ahead != null && abs(off) > 5 && b:'tick' > b:'dodged' + 6 && task:'door' == null,
            b:'dodged' = b:'tick';
            b:'aside' = false;
            _move_mouse(b, _aim_mouse(b, heading, b:'pitch' + 2 * _gauss(b), 2), 1, []),
        task:'door' == null && (_mouse_done(b) || (abs(off) > if(task:'short', 20, 75) && b:'at' >= length(b:'path') + 2)),
            _plan_travel(p, b, task, heading, off, d, mark)
    );

    if(!task:'going', if(task:'t' > task:'delay' && abs(off) < if(escort, 60, task:'lead'), task:'going' = true));
    if(!task:'going' || _open_door(p, b, task, x, y, z, heading), return());
    if(ahead == 'edge',
        safe = _footing(x - 0.7 * sin(heading), y, z + 0.7 * cos(heading), low);
        if(!safe || abs(off) > 25,
            // Not over that edge: brake, then wait until the view has come round or for another way.
            if(length(b:'queue') == 0,
                _keys(b, if(b:'v' > 0.15, -1, 0), 0, false, false);
                if(b:'v' < 0.03, _step_back(b, x, y, z))
            );
            if(!safe, task:'strayed' = true);
            task:'stuck' += 1;
            return()
        )
    );
    // This close to the mark or a corner they would circle around it: stop, turn, then go on.
    if(d < 2.5 && abs(off) > if(escort, 75, 45) && (mark || length(task:'route') > 1), return(_keys(b, 0, 0, false, false)));
    task:'run' += 1;

    keys = b:'strafe';
    strafe = if(mark && d < 3, 0, b:'at' < length(keys), keys:(b:'at'), 0);
    // Looking aside at something, or too close to an edge: strafe back on course.
    w = 1;
    if(b:'aside', strafe = if(abs(off) < 20, 0, off > 0, 1, -1));
    if(escort, strafe = 0);
    if(ahead == 'edge', strafe = if(off > 0, 1, -1));
    sprint = task:'gait' == 'sprint' && task:'run' > task:'sprint_after' && !task:'slow' && b:'tick' > b:'careful';
    // Nobody can sneak down a ledge: stand up for it.
    sneak = task:'gait' == 'sneak' && !_ledge_ahead(x, y, z, heading);
    _keys(b, w, strafe, sprint, sneak);
    _jump_along(p, b, task, x, y, z, d)
);

// Opens a closed door or gate on the way: looks at it while coming closer, clicks, and waits for it.
// True while busy with that.
_open_door(p, b, task, x, y, z, heading) -> (
    [fx, fz, by] = [-sin(heading), cos(heading), floor(y + 0.5)];
    near = first([0.5, 1, 1.5, 2, 2.5], _shut([floor(x + fx * _), by, floor(z + fz * _)]));
    if(near == null, task:'door' = null; return(false));
    door = [floor(x + fx * near) + 0.5, by + 0.7, floor(z + fz * near) + 0.5];
    if(
        task:'door' == 'clicked' && !_mouse_done(b), null,
        task:'door' != door,
            task:'door' = door;
            [yaw, pitch] = _aim(p, door);
            _move_mouse(b, _aim_mouse(b, yaw, pitch, 1.5), floor(_between(b, 1, 3)), []),
        _mouse_done(b),
            task:'door' = 'clicked';
            _cmd(b:'actor', 'use once');
            modify(p, 'swing');
            _still(b, 8)
    );
    if(near <= 1, task:'stuck' += 1);
    _keys(b, if(near > 1, 1, 0), 0, false, false);
    true
);

// What the next few steps lead to: 'wall', 'edge' (a drop, water, something that hurts) or null.
_ahead(b, x, y, z, d, low, way) -> (
    reach = min(0.6, d);
    found = null;
    for([[3 * b:'vx', 3 * b:'vz'], [-reach * sin(way), reach * cos(way)]],
        if(found != 'edge' && !_footing(x + _:0, y, z + _:1, low),
            [bx, by, bz] = [floor(x + _:0), floor(y + 0.5), floor(z + _:1)];
            found = if(_solid([bx, by, bz]) || _solid([bx, by + 1, bz]), 'wall', 'edge'))
    );
    found
);

// On the brink, with nothing under their middle: tap back to where they have firm ground.
_step_back(b, x, y, z) -> (
    here = floor(y + 0.5);
    if(_floor(x, y, z) == here, return());
    firm = first(map(range(8), [x + 0.4 * cos(45 * _), z + 0.4 * sin(45 * _)]), _floor(_:0, y, _:1) == here);
    if(firm != null, _step_towards(b, [floor(firm:0) + 0.5, y, floor(firm:1) + 0.5], 0))
);

// Followers keep their eyes on their leader while running, and W runs where they look. Where a wall or a drop
// is coming up in that direction, they look past it, only as far aside as they have to.
_watch_leader(p, b, task, heading) -> (
    [x, y, z] = b:'pos';
    o = player(task:'other');
    [ox, oy, oz] = query(o, 'pos');
    [yaw, pitch] = _aim(p, _face_of(o));
    aside = max(-70, min(70, _wrap(yaw - heading)));
    if(b:'tick' % 2 == 0 || task:'part' == null,
        reach = min(5, _dist(x, z, ox, oz));
        part = first([1, 0.8, 0.6, 0.4, 0.2],
            way = heading + _ * aside;
            _leads_to(x, y, z, x - reach * sin(way), z + reach * cos(way), 1.3, null));
        task:'part' = part || 0
    );
    if(b:'tick' < task:'narrow', task:'part' = min(task:'part', 0.2));
    _track_view(b, task, heading + task:'part' * aside, pitch)
);

// Keeps the view on something that moves: the hand speeds up and slows down smoothly, never quite exact.
_track_view(b, task, yaw, pitch) -> (
    fresh = task:'tracked' != b:'tick' - 1;
    task:'tracked' = b:'tick';
    if(fresh, task:'hand' = [0, 0]; task:'drift' = [0, 0]; task:'pan' = 0; task:'view' = yaw);
    task:'drift' = [0.94 * task:'drift':0 + 0.7 * _gauss(b), 0.94 * task:'drift':1 + 0.5 * _gauss(b)];
    task:'pan' = 0.7 * task:'pan' + 0.3 * max(-10, min(10, _wrap(yaw - task:'view')));
    task:'view' = yaw;
    [hx, hy] = task:'hand';
    [dx, dy] = [_wrap(yaw + task:'drift':0 - b:'yaw'), pitch + 2 + task:'drift':1 - b:'pitch'];
    hx += max(-3, min(3, 0.08 * dx + 0.56 * (task:'pan' - hx)));
    hy += max(-2, min(2, 0.04 * dy - 0.4 * hy));
    task:'hand' = [max(-16, min(16, hx)), hy];
    _move_mouse(b, [task:'hand'], 0, [])
);

_plan_travel(p, b, task, heading, off, d, mark) -> (
    b:'aside' = false;
    if(abs(off) > if(task:'going', 62, 12),
        // Far off course or just setting off: swing round, looking a little down like players do on foot.
        pitch = if(abs(b:'pitch' - 14) > 14, _between(b, 5, 22), b:'pitch' + 3 * _gauss(b));
        return(_move_mouse(b, _aim_mouse(b, heading, pitch, 5), floor(_between(b, 1, 7)), []))
    );
    if(mark && d < global_approach && d * abs(sin(off)) > 0.3,
        return(_move_mouse(b, _aim_mouse(b, heading, b:'pitch' + 2 * _gauss(b), 1.5), floor(_between(b, 2, 8)), [])));
    // Whoever only goes a short way keeps their mind on it: no detours, no sightseeing.
    if(task:'short',
        if(
            mark && d < 3, _still(b, 3),
            abs(off) < 4 && _rnd(b) < 0.9 - b:'temper', _still(b, floor(_between(b, 6, 15))),
            abs(off) > 7 || !_play_travel(p, b, heading, d, 6),
                _move_mouse(b, _aim_mouse(b, heading, b:'pitch' + 2 * _gauss(b), 2), floor(_between(b, 3, 10)), [])
        );
        return()
    );
    if(b:'tick' - b:'glanced' > 90 && d > 3 && _rnd(b) < global_glances * min(1, 2 * b:'temper'),
        seen = _someone_near(p, b, 16, heading, 62);
        if(seen != null,
            b:'glanced' = b:'tick';
            [yaw, pitch] = _aim(p, _face_of(seen));
            _move_mouse(b, _aim_mouse(b, yaw, pitch, 2.5), floor(_between(b, 4, 14)), []);
            b:'aside' = true;
            return()
        )
    );
    if(length(global_pois) > 0 && b:'tick' - b:'glanced' > 50 && d > 4,
        name = _poi_near(b, p, heading, 62);
        if(name != null && _rnd(b) < if(has(b:'seen', name), global_familiar, global_curious),
            b:'glanced' = b:'tick';
            b:'seen':name = b:'tick';
            [yaw, pitch] = _aim(p, _spot(b, name));
            _move_mouse(b, _aim_mouse(b, yaw, pitch, 1.5), floor(_between(b, 6, 16)), []);
            b:'aside' = true;
            return()
        )
    );
    if(mark && d < 3, return(_still(b, 3)));
    // Between obstacles there is no room to wander.
    open = length(task:'route') < 2;
    if(!open && abs(off) > 10,
        return(_move_mouse(b, _aim_mouse(b, heading, b:'pitch' + 2 * _gauss(b), 3), floor(_between(b, 1, 5)), [])));
    // Calm players leave the mouse alone for as long as they are roughly on course.
    if(open && abs(off) < 10 && d > global_approach && _rnd(b) < min(0.95, 2.2 - 6 * b:'temper'),
        return(_still(b, floor(min(_between(b, 15, 60), 3 * (d - global_approach))))));
    // Nobody runs dead straight: lean a little to one side, then to the other.
    b:'lean' = 0.6 * b:'lean' + (0.3 + 1.6 * b:'temper') * global_lean * _gauss(b);
    lean = if(open, b:'lean' * max(0, min(1, (d - 6) / 12)), 0);
    if(!_play_travel(p, b, heading + lean, d, null), _move_mouse(b, _aim_mouse(b, heading, b:'pitch', 3), 4, []))
);

// Jumps up steps, and now and then just for the fun of it: mostly single jumps, sometimes a chain.
_jump_along(p, b, task, x, y, z, d) -> (
    on_ground = query(p, 'on_ground');
    task:'stuck' = if(task:'run' > 5 && b:'v' < 0.03, task:'stuck' + 1, max(0, task:'stuck' - 2));
    if(task:'wet' && b:'space' == 0, return(_space(b, 20)));
    if(!on_ground || b:'space' > 0, return());
    way = if(b:'v' > 0.05, atan2(-b:'vx', b:'vz'), b:'yaw');
    if(_step_ahead(x, y, z, way, if(b:'sprint', 1.4, b:'sneak', 0.5, 1.0)) || task:'stuck' % 14 == 3,
        // At a run they would fly right over a narrow ledge: slow down for it.
        if(b:'sprint' && (!_clear(x, y, z, x - 4 * sin(way), z + 4 * cos(way), 0.2)
                || !_footing(x - 3.5 * sin(way), y + 1, z + 3.5 * cos(way), floor(y + 0.5))),
            b:'careful' = b:'tick' + 12;
            return()
        );
        task:'jumps' += 1;
        return(_space(b, 1))
    );
    if(task:'gait' == 'sprint' && task:'run' > 8 && d > 5 && _rnd(b) < 0.011 * b:'energy',
        hold = min(_pick(b, [1, 1, 1, 1, 1, 14, 26, 38, 50]), 12 * floor((d - 4) / 3.4));
        far = 4.5 + 3.4 * floor(hold / 12);
        if(_clear(x, y, z, x - far * sin(way), z + far * cos(way), 0.35),
            task:'jumps' += 1;
            _space(b, hold)
        )
    )
);

// True when a 1-block step is ahead within `reach` blocks and there is room to climb it.
_step_ahead(x, y, z, yaw, reach) -> (
    fx = -sin(yaw);
    fz = cos(yaw);
    by = floor(y + 0.5);
    if(_solid([floor(x), by + 2, floor(z)]), return(false));
    found = false;
    for([0.45, reach],
        bx = floor(x + fx * _);
        bz = floor(z + fz * _);
        if(_solid([bx, by, bz]) && !_solid([bx, by + 1, bz]) && !_solid([bx, by + 2, bz])
            && !_low([bx, by, bz]),
            found = true)
    );
    found
);

_ledge_ahead(x, y, z, yaw) -> (
    level = _floor(x - 0.5 * sin(yaw), y, z + 0.5 * cos(yaw));
    level != null && level < floor(y + 0.5)
);

// Slabs and stairs are walked up without jumping.
_low(pos) -> block_tags(pos, 'stairs') || (block_tags(pos, 'slabs') && block_state(pos, 'type') == 'bottom');

// Queues a short key tap that moves the actor towards a point.
_step_towards(b, target, wait) -> (
    [x, y, z] = b:'pos';
    [dx, dz] = [target:0 - x, target:2 - z];
    d = sqrt(dx ^ 2 + dz ^ 2);
    if(d < 0.05, return());
    ahead = (cos(b:'yaw') * dz - sin(b:'yaw') * dx) / d;
    left = (cos(b:'yaw') * dx + sin(b:'yaw') * dz) / d;
    // Distance covered by a tap of 1, 2, 3 ... ticks, coasting included.
    ticks = 1;
    for([0.33, 0.55, 0.77, 0.99], if(d > _, ticks = _i + 2));
    b:'queue' += [wait, 'keys', [if(abs(ahead) > 0.38, if(ahead > 0, 1, -1), 0), if(abs(left) > 0.38, if(left > 0, 1, -1), 0)]];
    b:'queue' += [ticks - 1, 'keys', [0, 0]]
);

// ---------------------------------------------------------------------------------------------
// Finding the way

global_unsafe = {'cactus', 'magma_block', 'campfire', 'soul_campfire', 'fire', 'soul_fire', 'sweet_berry_bush', 'cobweb', 'powder_snow'};

// Blocks that are in the way. Open doors, gates and trapdoors are not, nor those they can open.
_solid(pos) -> blocks_movement(pos) && !(block_state(pos, 'open') == 'true' && str(block(pos)) != 'barrel') && !_shut(pos);

// True for a closed door or gate that opens by hand.
_shut(pos) -> block_state(pos, 'open') == 'false'
    && (block_tags(pos, 'mob_interactable_doors') || block_tags(pos, 'fence_gates'));

// Where the feet would be at (x, z) for someone coming from height y: up to 1 block up, 3 down.
// Null where they cannot go: walls, fences, water, deep drops, things that hurt.
_floor(x, y, z) -> (
    [bx, by, bz] = [floor(x), floor(y + 0.5), floor(z)];
    level = first([by + 1, by, by - 1, by - 2, by - 3], _solid([bx, _ - 1, bz]) || liquid([bx, _ - 1, bz]));
    if(level == null || liquid([bx, level - 1, bz]) || _solid([bx, level, bz]) || _solid([bx, max(level, by) + 1, bz]),
        return(null));
    under = [bx, level - 1, bz];
    if(has(global_unsafe, str(block(under))) || has(global_unsafe, str(block([bx, level, bz]))), return(null));
    if(level > by && (block_tags(under, 'fences') || block_tags(under, 'walls') || block_tags(under, 'fence_gates')), return(null));
    level
);

// True when they can stand at (x, z), and not lower than `low`.
_footing(x, y, z, low) -> (level = _floor(x, y, z); level != null && level >= low);

// Whether a straight run from here to (tx, tz) stays on ground they can walk, with this much room to
// both sides (shoulders take 0.3): false, or [the level it ends on].
_clear(x, y, z, tx, tz, room) -> (
    d = _dist(x, z, tx, tz);
    if(d < 0.1, return([floor(y + 0.5)]));
    steps = ceil(d / 0.5);
    [sx, sz] = [(tx - x) / steps, (tz - z) / steps];
    [wx, wz] = [(z - tz) / d * room, (tx - x) / d * room];
    [height, lowest] = [y, y];
    loop(steps,
        [cx, cz] = [x + sx * (_ + 1), z + sz * (_ + 1)];
        left = _floor(cx + wx, height, cz + wz);
        right = _floor(cx - wx, height, cz - wz);
        // Whichever foot is lower has to make it up the next step.
        if(left == null || right == null || abs(left - right) > 1 || max(left, right) > lowest + 1.1, return(false));
        // Jumping up a step takes headroom where they jump.
        if(max(left, right) > height + 0.6 && _solid([floor(cx - sx), floor(height + 2.5), floor(cz - sz)]), return(false));
        height = max(left, right);
        lowest = min(left, right)
    );
    [height]
);

// The same, and it ends on this level (null: any).
_leads_to(x, y, z, tx, tz, room, level) -> (
    way = _clear(x, y, z, tx, tz, room);
    way && (level == null || way:0 == level)
);

// Makes sure the task has a route: points to pass, none when the way is clear. False while still
// looking for the first one. `again` looks for a new route and keeps to the old one meanwhile.
_find_way(p, b, task, target, again) -> (
    if(task:'search' == null && (again || !has(task, 'route')),
        // In the air there is no telling which level they are on.
        if(!query(p, 'on_ground'), return(has(task, 'route')));
        [x, y, z] = b:'pos';
        // Without a floor at the target's height, any level will do.
        level = _floor(target:0, target:1, target:2);
        if(_leads_to(x, y, z, target:0, target:2, 0.6, level), task:'route' = []; return(true));
        task:'search' = _search([floor(x), floor(y + 0.5), floor(z)], [floor(target:0), level, floor(target:2)])
    );
    if(task:'search' != null,
        found = _search_on(task:'search', global_cells);
        if(found != null,
            // A long way round: go as far as they know, and look again from there.
            task:'partly' = task:'search':'cut' && task:'lost' < 5;
            if(task:'kind' == 'walk' && !task:'search':'reached' && !task:'partly',
                [px, py, pz] = found:(length(found) - 1);
                logger('warn', str('[stage] %s cannot get to %.1f %.1f %.1f, going to %.1f %.1f %.1f instead',
                    b:'actor', target:0, target:1, target:2, px, py, pz));
                task:'target' = [px, py, pz]
            );
            task:'route' = found;
            task:'search' = null
        )
    );
    has(task, 'route')
);

// The point to run for now: the furthest one along the route that is in plain sight.
_next_point(b, task, tx, tz) -> (
    route = task:'route';
    [x, y, z] = b:'pos';
    if(length(route) > 1 && b:'tick' % 3 == 0,
        while(length(route) > 1 && _leads_to(x, y, z, route:1:0, route:1:2, 0.6, route:1:1), 8, delete(route, 0)));
    if(length(route) > 1 && _dist(x, z, route:0:0, route:0:2) < 0.6, delete(route, 0));
    if(length(route) < 2, [tx, tz, true, null], [route:0:0, route:0:2, false, route:0:1])
);

// A* over block columns, spread over several ticks. Cells waiting to be visited are kept in lists by
// estimated total cost, in tenths of a block.
_search(start, goal) -> (
    h = _estimate(start, goal);
    {'goal' -> goal, 'open' -> {h -> [start]}, 'low' -> h, 'high' -> h, 'cost' -> {start -> 0}, 'from' -> {},
        'done' -> {}, 'best' -> start, 'best_h' -> h, 'reached' -> false}
);
_estimate(cell, goal) -> (
    [dx, dz] = [abs(goal:0 - cell:0), abs(goal:2 - cell:2)];
    10 * max(dx, dz) + 4 * min(dx, dz) + if(goal:1 == null, 0, 6 * abs(goal:1 - cell:1))
);

global_sides = [[1, 0], [0, 1], [-1, 0], [0, -1]];

// Visits some more cells. Null while undecided, else the route: to the goal, or as near as it gets.
_search_on(s, cells) -> (
    [gx, gy, gz] = s:'goal';
    open = s:'open';
    done = s:'done';
    loop(cells,
        while(s:'low' <= s:'high' && length(open:(s:'low')) == 0, 100000, s:'low' += 1);
        if(s:'low' > s:'high' || length(done) > 8000,
            s:'reached' = s:'best_h' == 0;
            s:'cut' = !s:'reached' && s:'low' <= s:'high';
            return(_trace(s, s:'best'))
        );
        bucket = open:(s:'low');
        cell = bucket:(length(bucket) - 1);
        delete(bucket, length(bucket) - 1);
        if(has(done, cell), continue());
        done += cell;
        [cx, cy, cz] = cell;
        if(cx == gx && cz == gz && (gy == null || cy == gy), s:'reached' = true; return(_trace(s, cell)));
        cost = s:'cost':cell;
        low = _solid([cx, cy + 2, cz]);   // no headroom to jump from here
        around = map(global_sides, level = _floor(cx + _:0 + 0.5, cy, cz + _:1 + 0.5); if(low && level > cy, null, level));
        // People keep a little distance from walls.
        tight = if(length(filter(around, _ == null)) == 0, 0, 4);
        for(global_sides,
            level = around:_i;
            if(level != null, _reach(s, cell, [cx + _:0, level, cz + _:1], cost + 10 + tight + 6 * abs(level - cy)));
            // Diagonally only on level ground, and never around a corner that is in the way.
            turn = global_sides:((_i + 1) % 4);
            if(level == cy && around:((_i + 1) % 4) == cy,
                [dx, dz] = [_:0 + turn:0, _:1 + turn:1];
                if(_floor(cx + dx + 0.5, cy, cz + dz + 0.5) == cy, _reach(s, cell, [cx + dx, cy, cz + dz], cost + 14 + tight))
            )
        )
    );
    null
);

_reach(s, from, cell, cost) -> (
    known = s:'cost':cell;
    if(known != null && known <= cost, return());
    s:'cost':cell = cost;
    s:'from':cell = from;
    h = _estimate(cell, s:'goal');
    if(h < s:'best_h', s:'best' = cell; s:'best_h' = h);
    f = cost + h;
    open = s:'open';
    if(!has(open, f), open:f = []);
    open:f += cell;
    if(f < s:'low', s:'low' = f);
    if(f > s:'high', s:'high' = f)
);

_trace(s, cell) -> (
    back = [];
    while(cell != null, 5000, back += [cell:0 + 0.5, cell:1, cell:2 + 0.5]; cell = s:'from':cell);
    map(range(length(back)), back:(length(back) - 1 - _))
);

// ---------------------------------------------------------------------------------------------
// Looking and hanging out

_tick_turn(p, b, task) -> (
    if(task:'t' == 1, _keys(b, 0, 0, false, false));
    point = _focus(task);
    if(point == null, return(null));
    if(!has(task, 'by'),
        // React first, unless there is hardly any time.
        task:'by' = task:'ticks';
        _still(b, floor(min(6, task:'ticks' * 0.25) * _rnd(b)));
        task:'aimed' = false
    );
    if(!task:'aimed' && _mouse_done(b),
        [yaw, pitch] = _aim(p, point);
        _move_mouse(b, _fit(_aim_mouse(b, yaw, pitch, if(task:'other', 1.6, 0.4)), max(1, task:'ticks' - task:'t')), 0, []);
        task:'aimed' = true;
        return(null)
    );
    if(task:'aimed' && _mouse_done(b), _idling(task:'target', task:'other', task:'other' == null), null)
);

_tick_idle(p, b, task) -> (
    if(!has(task, 'home'),
        task:'home' = b:'pos';
        task:'next' = floor(_between(b, 8, 36))
    );
    if(task:'t' == 1, _keys(b, 0, 0, false, false));
    if(task:'typing' > 0,
        // Nobody moves while typing.
        task:'typing' += -1;
        if(task:'typing' == 0, say(b:'actor', task:'line'));
        if(b:'at' >= length(b:'path'), _still(b, 2));
        return(null)
    );
    _watch(p, b, task);
    if(!task:'attentive' && !_engaged(task), _fidget(p, b, task));
    null
);

// The point an action is about: a fixed target, another player's face or a point of interest.
_focus(task) -> (
    if(task:'target' != null, return(task:'target'));
    o = if(task:'other' != null, player(task:'other'), null);
    if(o != null, _face_of(o), has(global_pois, task:'other'), slice(global_pois:(task:'other'), 0, 3), null)
);
_face_of(o) -> ([x, y, z] = query(o, 'pos'); [x, y + query(o, 'eye_height') - 0.1, z]);

// True for a while after somebody was told to look at something.
_engaged(task) -> task:'t' < global_attention && _focus(task) != null;

// Looks around while standing: mostly at what matters, with glances elsewhere.
_watch(p, b, task) -> (
    if(!_mouse_done(b), return());
    point = _focus(task);
    if(point == null && !task:'attentive',
        near = _someone_near(p, b, 9, null, 180);
        if(near != null, point = _face_of(near))
    );
    if(!task:'attentive' && !_engaged(task) && _gaze(p, b, task, point != null), return());
    rest = _pick(b, global_human:'idle'):3;
    if(point == null,
        // Alone: look around as much as players do, big and small in the same proportion.
        _look_around(b, _pick(b, global_human:'idle'));
        b:'rest' += floor(_between(b, 0, 16));
        return()
    );
    [yaw, pitch] = _aim(p, point);
    off = sqrt(_wrap(yaw - b:'yaw') ^ 2 + (pitch - b:'pitch') ^ 2);
    if(
        off > if(task:'attentive', 1.5, 7), _move_mouse(b, _aim_mouse(b, yaw, pitch, if(task:'attentive', 0.3, 2)), rest, []),
        task:'attentive', _still(b, 5),
        _engaged(task), _look_around(b, _pick(b, global_steady)); b:'rest' += floor(_between(b, 8, 40)),
        // Look at something else for a while: snapping straight back would look like a twitch.
        _rnd(b) < global_wander, _look_around(b, _pick(b, global_aside)); b:'rest' += floor(_between(b, 16, 50)),
        _look_around(b, _pick(b, global_small)); b:'rest' += floor(_between(b, 0, 12))
    )
);

// Takes in a point of interest: looks at one to three spots of it, a second or four each. False when
// there is none in sight or they don't feel like it.
_gaze(p, b, task, company) -> (
    if(length(global_pois) == 0, return(false));
    if(b:'gaze' == null,
        // First things first: whoever they have just turned to.
        if(company && task:'t' < 40, return(false));
        name = _poi_near(b, p, null, 180);
        if(name == null, return(false));
        // Once looked at, leave it for a while.
        if(has(b:'seen', name) && b:'tick' - b:'seen':name < if(company, 300, 100), return(false));
        mood = if(!has(b:'seen', name), global_curious, company, global_familiar, 2 * global_familiar);
        if(_rnd(b) >= mood, return(false));
        b:'seen':name = b:'tick';
        b:'gaze' = [name, floor(_between(b, 1, 4))]
    );
    [name, spots] = b:'gaze';
    b:'gaze' = if(spots > 1, [name, spots - 1], null);
    if(!has(global_pois, name), b:'gaze' = null; return(false));
    [yaw, pitch] = _aim(p, _spot(b, name));
    _move_mouse(b, _aim_mouse(b, yaw, pitch, 1.5), floor(_between(b, 30, 80)), []);
    true
);

// Somewhere on a point of interest.
_spot(b, name) -> (
    [x, y, z, size] = global_pois:name;
    [x + size * _between(b, -0.7, 0.7), y + size * _between(b, -0.5, 0.8), z + size * _between(b, -0.7, 0.7)]
);

// Plays a recorded idle movement, mirrored where it would end up staring at the sky or the floor.
_look_around(b, rec) -> (
    side = if(_rnd(b) < 0.5, 1, -1);
    down = _sum(rec:2) * global_unit;
    tilt = if(b:'pitch' + down > 45 || b:'pitch' + down < -30, -0.6, 1);
    _move_mouse(b, map(rec:1, [_ * global_unit * side, rec:2:_i * global_unit * tilt]), rec:3, [])
);

// Nobody stands perfectly still: small steps, jumps, crouches, punches, scrolling through the hotbar.
// Real players hold a movement key about 18% of the time while they hang around in one place.
_fidget(p, b, task) -> (
    if(length(b:'queue') > 0, return());
    task:'next' += -1;
    if(task:'next' > 0, return());
    task:'next' = floor(_between(b, 4, 44) / b:'energy');
    [x, y, z] = b:'pos';
    [hx, hy, hz] = task:'home';
    off = _dist(x, z, hx, hz);
    if(off > 0.75 || (off > 0.3 && _rnd(b) < 0.45), return(_step_towards(b, task:'home', 0)));
    what = _rnd(b);
    if(
        what < 0.7,
            ticks = _pick(b, [1, 2, 2, 2, 3, 3, 4]);
            keys = null;
            loop(5,
                option = _pick(b, [[1, 0], [-1, 0], [0, 1], [0, -1], [0, 1], [0, -1], [1, 1], [1, -1], [-1, -1]]);
                if(keys == null && _room(x, y, z, b:'yaw', option, 0.12 + 0.22 * ticks, task:'home'), keys = option)
            );
            if(keys != null,
                b:'queue' += [0, 'keys', keys];
                b:'queue' += [ticks - 1, 'keys', [0, 0]]),
        what < 0.78, _gesture(p, b, 'crouch'),
        what < 0.86, _gesture(p, b, 'jump'),
        what < 0.93, _gesture(p, b, 'punch'),
        _scroll(p, b)
    )
);

// True when a step of d blocks with these keys stays on the same floor and close to home.
_room(x, y, z, yaw, keys, d, home) -> (
    way = yaw - atan2(keys:1, keys:0);
    [sx, sz] = [-sin(way), cos(way)];
    if(_dist(x + d * sx, z + d * sz, home:0, home:2) > 0.9, return(false));
    [tx, tz] = [x + (d + 0.35) * sx, z + (d + 0.35) * sz];
    _floor(tx, y, tz) == floor(y + 0.5) && _clear(x, y, z, tx, tz, 0.35)
);

// Scrolls to another filled hotbar slot and back.
_scroll(p, b) -> (
    now = query(p, 'selected_slot');
    filled = filter(range(9), _ != now && inventory_get(p, _) != null);
    if(length(filled) == 0, return());
    other = _pick(b, filled);
    b:'queue' += [0, 'slot', other];
    b:'queue' += [floor(_between(b, 6, 40)), 'slot', now]
);

_gesture(p, b, name) -> (
    if(
        name == 'crouch',
            loop(floor(_between(b, 2, 5)),
                b:'queue' += [floor(_between(b, 1, 3)), 'duck', true];
                b:'queue' += [floor(_between(b, 1, 4)), 'duck', false]),
        name == 'jump', b:'queue' += [0, 'jump', null],
        name == 'punch', loop(floor(_between(b, 1, 4)), b:'queue' += [floor(_between(b, 4, 9)), 'swing', null]),
        name == 'nod', _shake_head(b, 0, _between(b, 14, 24)),
        name == 'shake', _shake_head(b, _between(b, 20, 34), 0),
        throw('stage: gesture must be crouch, jump, nod, shake or punch, not ' + name)
    )
);

// Two or three swings of the view around where it was, ending near it.
_shake_head(b, dyaw, dpitch) -> (
    path = _stroke(b, dyaw / 2, dpitch / 2);
    side = -1;
    loop(floor(_between(b, 2, 4)),
        size = _between(b, 0.85, 1.1) * side;
        for(_fit(_stroke(b, dyaw * size, dpitch * size), 5), path += _);
        side = -side
    );
    [ty, tp] = [_sum(map(path, _:0)), _sum(map(path, _:1))];
    for(_fit(_stroke(b, _gauss(b) - ty, _gauss(b) - tp), 5), path += _);
    b:'queue' += [0, 'mouse', path]
);

// ---------------------------------------------------------------------------------------------
// Utilities

// The nearest other player worth a look, or null: not a spectator, and not further than `angle`
// degrees from `heading` (null: any direction).
_someone_near(p, b, reach, heading, angle) -> (
    [x, y, z] = b:'pos';
    best = null;
    best_d = reach;
    for(player('*'),
        if(_ != p && query(_, 'gamemode') != 'spectator',
            [ox, oy, oz] = query(_, 'pos');
            d = _dist(x, z, ox, oz);
            if(d > 0.5 && d < best_d && abs(oy - y) < 8
                && (heading == null || abs(_wrap(atan2(x - ox, oz - z) - heading)) < angle),
                best = _;
                best_d = d)
        )
    );
    best
);

// A point of interest in sight, no further than `angle` degrees from `heading` (null: any direction):
// the one they have not looked at for the longest time, or null.
_poi_near(b, p, heading, angle) -> (
    [x, y, z] = b:'pos';
    eyes = y + query(p, 'eye_height');
    best = null;
    best_seen = null;
    for(keys(global_pois),
        [tx, ty, tz, size] = global_pois:_;
        d = sqrt((tx - x) ^ 2 + (ty - eyes) ^ 2 + (tz - z) ^ 2);
        seen = if(has(b:'seen', _), b:'seen':_, -1);
        if(d > max(1, size) && d < 8 * (size + 1) && (best == null || seen < best_seen)
            && (heading == null || abs(_wrap(atan2(x - tx, tz - z) - heading)) < angle)
            && _in_sight(x, eyes, z, tx, ty, tz, d, size),
            best = _;
            best_seen = seen)
    );
    best
);

// True when nothing is in between, up to `size` blocks before the point.
_in_sight(x, y, z, tx, ty, tz, d, size) -> (
    first(range(1, 2 * (d - size - 1)), part = _ / 2 / d;
        blocks_movement([floor(x + (tx - x) * part), floor(y + (ty - y) * part), floor(z + (tz - z) * part)])) == null
);

// Yaw and pitch for the actor's eyes to look at a point.
_aim(p, target) -> (
    [x, y, z] = query(p, 'pos');
    [tx, ty, tz] = target;
    dx = tx - x;
    dz = tz - z;
    dy = ty - (y + query(p, 'eye_height'));
    [atan2(-dx, dz), -atan2(dy, sqrt(dx * dx + dz * dz))]
);

_cmd(actor, rest) -> run('player ' + actor + ' ' + rest);

_wrap(angle) -> ((angle + 180) % 360) - 180;

_dist(x, z, tx, tz) -> sqrt((tx - x) * (tx - x) + (tz - z) * (tz - z));

_player_names() -> (
    names = {'Steve', 'Alex'};
    for(player('all'), names += query(_, 'name'));
    keys(names)
);
