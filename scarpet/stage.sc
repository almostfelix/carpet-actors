// stage.sc: choreography helpers for Carpet fake players ("actors"), so scenes can be staged for
// Replay Mod to record. Needs Carpet (https://github.com/gnembon/fabric-carpet), 26.1 or newer.
//
// Install: copy to <world>/scripts/stage.sc, then `/script load stage`.
//
// Chat / command blocks:
//   /stage walk_to <actor> <x y z> [walk|sprint|sneak]   closed-loop walk, stops within ~0.6 blocks
//   /stage turn_to <actor> <x y z> <ticks>               smooth head/body turn to look at a point
//   /stage face <actor> <other> <ticks>                  smooth turn to look at another player's eyes
//   /stage follow <actor> <other> <distance>             keep about <distance> blocks behind <other>
//   /stage stop <actor>                                  cancel the action, release all keys
//   /stage say <actor> <text>                            fake chat line "<Actor> text" to real players
//   /stage status                                        list running actions
//
// Datapack functions are parsed before this app registers /stage, so they must call the same
// helpers through /script, which is always there:
//   script in stage run walk_to('Steve', [1.5, -60, -1.2], 'sprint')
//   script in stage run turn_to('Steve', [0, -58, 0], 20)
//   script in stage run face('Steve', 'Alex', 15)
//   script in stage run follow('Alex', 'Steve', 2.5)
//   script in stage run stop('Steve')
//   script in stage run say('Steve', 'Nice base!')
//
// Each actor runs one action at a time; starting a new one replaces the current one. Actions on an
// actor that has not finished spawning yet wait for it (up to 10 s). Everything runs in the
// overworld. Results (arrival error, time, jumps) go to the server log with a "[stage]" prefix.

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
        'stop <actor>' -> 'stop',
        'say <actor> <line>' -> 'say',
        'status' -> 'status',
    },
    'arguments' -> {
        'actor' -> {'type' -> 'term', 'suggester' -> _(args) -> _player_names()},
        'other' -> {'type' -> 'term', 'suggester' -> _(args) -> _player_names()},
        'target' -> {'type' -> 'location'},
        'gait' -> {'type' -> 'term', 'options' -> ['walk', 'sprint', 'sneak']},
        'ticks' -> {'type' -> 'int', 'min' -> 1, 'max' -> 1200, 'suggest' -> [20]},
        'distance' -> {'type' -> 'float', 'min' -> 0.5, 'max' -> 64, 'suggest' -> [2.5]},
        'line' -> {'type' -> 'text'},
    },
};

// Tuning. Walking moves ~0.22 blocks/tick, sprinting ~0.28.
global_arrive_radius = 0.6;   // always stop inside this horizontal distance
global_arrive_slack = 0.25;   // stop early when the predicted coast ends this close
global_coast_factor = 1.2;    // ground friction: coasting distance ~= 1.2 x speed per tick
global_turn_gain = 0.4;       // fraction of the heading error corrected per tick (smoothing)
global_max_turn_walk = 14;    // degrees per tick
global_max_turn_sprint = 10;
global_turn_in_place = 70;    // stop walking while the heading is off by more than this
global_sprint_brake = 2.0;    // drop from sprint to walk this close to the target
global_wait_for_actor = 200;  // ticks an action waits for its actor to appear

global_tasks = {};

// ---------------------------------------------------------------------------------------------
// Public helpers (also callable with /script in stage run ...)

help() -> (
    print('stage: walk_to <actor> <x y z> [walk|sprint|sneak], turn_to <actor> <x y z> <ticks>, '
        + 'face <actor> <other> <ticks>, follow <actor> <other> <distance>, stop <actor>, '
        + 'say <actor> <text>, status');
    null
);

walk_to(actor, target, gait) -> (
    if(gait != 'walk' && gait != 'sprint' && gait != 'sneak',
        throw('stage: gait must be walk, sprint or sneak, not ' + gait));
    _start(actor, {
        'kind' -> 'walk',
        'target' -> target,
        'gait' -> gait,
        'phase' -> 'move',
        'forward' -> false,
        'last' -> null,
        'min_d' -> 1000000,
        'stuck' -> 0,
        'jump_cd' -> 0,
        'jumps' -> 0,
        'ticks' -> 0,
    });
    null
);

turn_to(actor, target, ticks) -> (
    _start(actor, {'kind' -> 'turn', 'target' -> target, 'other' -> null, 'duration' -> max(1, ticks), 't' -> 0});
    null
);

face(actor, other, ticks) -> (
    _start(actor, {'kind' -> 'turn', 'target' -> null, 'other' -> other, 'duration' -> max(1, ticks), 't' -> 0});
    null
);

follow(actor, other, distance) -> (
    _start(actor, {
        'kind' -> 'follow',
        'other' -> other,
        'distance' -> distance,
        'gait' -> 'walk',
        'forward' -> false,
        'last' -> null,
        'stuck' -> 0,
        'jump_cd' -> 0,
        'jumps' -> 0,
        'ticks' -> 0,
    });
    null
);

stop(actor) -> (
    delete(global_tasks, actor);
    _cmd(actor, 'stop');
    null
);

say(actor, line) -> (
    p = player(actor);
    name = if(p, query(p, 'name'), actor);
    print(filter(player('all'), query(_, 'player_type') != 'fake'), '<' + name + '> ' + line);
    null
);

status() -> (
    if(length(global_tasks) == 0, print('stage: no running actions'));
    for(keys(global_tasks), print('stage: ' + _ + ' ' + global_tasks:_:'kind'));
    null
);

// ---------------------------------------------------------------------------------------------
// Tick loop

__on_tick() -> for(keys(global_tasks), _tick_task(_));

__on_close() -> for(keys(global_tasks), _cmd(_, 'stop'));

_tick_task(actor) -> (
    task = global_tasks:actor;
    p = player(actor);
    if(p == null,
        task:'missing' = task:'missing' + 1;
        if(task:'missing' > global_wait_for_actor,
            logger('warn', '[stage] ' + actor + ' never appeared, dropping ' + task:'kind');
            delete(global_tasks, actor),
            global_tasks:actor = task
        );
        return()
    );
    kind = task:'kind';
    next = if(
        kind == 'walk', _tick_walk(actor, p, task),
        kind == 'turn', _tick_turn(actor, p, task),
        kind == 'follow', _tick_follow(actor, p, task),
        null
    );
    // A newer command may have replaced this task during the tick: only write back our own.
    current = global_tasks:actor;
    if(current != null && current:'id' == task:'id',
        if(next == null, delete(global_tasks, actor), global_tasks:actor = next)
    );
);

_tick_walk(actor, p, task) -> (
    [x, y, z] = query(p, 'pos');
    [tx, ty, tz] = task:'target';
    d = _dist(x, z, tx, tz);
    v = _speed(task, x, z);
    task:'last' = [x, y, z];
    task:'ticks' = task:'ticks' + 1;

    if(task:'phase' == 'settle',
        if(v < 0.005 || task:'ticks' > task:'settle_by',
            logger('info', str('[stage] %s arrived at %.2f %.2f %.2f, %.2f blocks from target, %d ticks, %d jumps',
                query(p, 'name'), x, y, z, d, task:'ticks', task:'jumps'));
            return(null)
        );
        return(task)
    );

    task:'min_d' = min(task:'min_d', d);
    coast = v * global_coast_factor;
    overshooting = task:'min_d' < 1.5 && d > task:'min_d' + 0.05;
    if(d <= global_arrive_radius || d - coast <= global_arrive_slack || overshooting,
        _cmd(actor, 'move');   // releases forward, sprint and sneak
        task:'phase' = 'settle';
        task:'settle_by' = task:'ticks' + 20;
        return(task)
    );

    if(task:'gait' == 'sprint' && d < global_sprint_brake && !task:'braked',
        _cmd(actor, 'unsprint');
        task:'braked' = true
    );
    task = _steer(actor, p, task, x, y, z, tx, tz, v);
    if(task:'stuck' > 40,
        logger('warn', str('[stage] %s is blocked at %.2f %.2f %.2f, %.2f blocks from target', query(p, 'name'), x, y, z, d));
        _cmd(actor, 'move');
        return(null)
    );
    task
);

_tick_follow(actor, p, task) -> (
    o = player(task:'other');
    if(o == null, _cmd(actor, 'move'); return(task));
    [x, y, z] = query(p, 'pos');
    [ox, oy, oz] = query(o, 'pos');
    d = _dist(x, z, ox, oz);
    v = _speed(task, x, z);
    task:'last' = [x, y, z];
    want = task:'distance';
    gait = if(d > want + 5, 'sprint', 'walk');
    if(gait != task:'gait',
        _cmd(actor, if(gait == 'sprint', 'sprint', 'unsprint'));
        task:'gait' = gait
    );
    if(d - v * global_coast_factor > want + 0.5,
        task = _steer(actor, p, task, x, y, z, ox, oz, v),
        // Close enough: stand still but keep looking at the leader.
        if(task:'forward', _cmd(actor, 'move'); task:'forward' = false; task:'gait' = 'walk');
        _look_towards(actor, p, ox, oy + query(o, 'eye_height'), oz, global_max_turn_walk)
    );
    task
);

_tick_turn(actor, p, task) -> (
    target = task:'target';
    if(task:'other',
        o = player(task:'other');
        if(o == null, return(task));
        [ox, oy, oz] = query(o, 'pos');
        target = [ox, oy + query(o, 'eye_height'), oz]
    );
    [yaw, pitch] = _aim(p, target);
    if(task:'t' == 0,
        task:'yaw0' = query(p, 'yaw');
        task:'pitch0' = query(p, 'pitch')
    );
    task:'t' = task:'t' + 1;
    s = min(1, task:'t' / task:'duration');
    e = s * s * (3 - 2 * s);   // smoothstep: ease in and out
    _look(actor, p, task:'yaw0' + _wrap(yaw - task:'yaw0') * e, task:'pitch0' + (pitch - task:'pitch0') * e);
    if(s >= 1, null, task)
);

// ---------------------------------------------------------------------------------------------
// Steering

// One tick of closed-loop steering towards (tx, tz): turn smoothly, hold forward, jump 1-block steps.
_steer(actor, p, task, x, y, z, tx, tz, v) -> (
    desired = atan2(-(tx - x), tz - z);
    yaw = query(p, 'yaw');
    delta = _wrap(desired - yaw);
    max_turn = if(task:'gait' == 'sprint', global_max_turn_sprint, global_max_turn_walk);
    step = if(abs(delta) < 0.5, delta, max(-max_turn, min(max_turn, delta * global_turn_gain)));
    yaw = yaw + step;
    _look(actor, p, yaw, query(p, 'pitch') * 0.8);

    forward = abs(delta) <= global_turn_in_place;
    if(forward != task:'forward',
        if(forward,
            _cmd(actor, 'move forward');
            if(task:'gait' == 'sprint' && !task:'braked', _cmd(actor, 'sprint'));
            if(task:'gait' == 'sneak', _cmd(actor, 'sneak')),
            _cmd(actor, 'move')
        );
        task:'forward' = forward
    );

    task:'jump_cd' = max(0, task:'jump_cd' - 1);
    on_ground = query(p, 'on_ground');
    if(forward && on_ground && task:'ticks' > 3 && v < 0.03, task:'stuck' = task:'stuck' + 1, task:'stuck' = 0);
    reach = if(task:'gait' == 'sprint' && !task:'braked', 1.4, 1.0);
    if(forward && on_ground && task:'jump_cd' == 0 && (_step_ahead(x, y, z, yaw, reach) || task:'stuck' == 3),
        _cmd(actor, 'jump');
        task:'jumps' = task:'jumps' + 1;
        task:'jump_cd' = 8
    );
    task
);

// True when a 1-block step is ahead within `reach` blocks and there is room to climb it.
_step_ahead(x, y, z, yaw, reach) -> (
    fx = -sin(yaw);
    fz = cos(yaw);
    by = floor(y + 0.001);
    if(blocks_movement([floor(x), by + 2, floor(z)]), return(false));
    found = false;
    for([0.45, reach],
        bx = floor(x + fx * _);
        bz = floor(z + fz * _);
        if(blocks_movement([bx, by, bz]) && !blocks_movement([bx, by + 1, bz]) && !blocks_movement([bx, by + 2, bz]),
            found = true)
    );
    found
);

_look_towards(actor, p, tx, ty, tz, max_turn) -> (
    [yaw, pitch] = _aim(p, [tx, ty, tz]);
    cur = query(p, 'yaw');
    delta = _wrap(yaw - cur);
    step = if(abs(delta) < 0.5, delta, max(-max_turn, min(max_turn, delta * global_turn_gain)));
    cp = query(p, 'pitch');
    _look(actor, p, cur + step, cp + (pitch - cp) * global_turn_gain)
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

// Turns the actor with `/player <name> look at <point>`, a point 10 blocks away along yaw/pitch.
// Not `/player <name> look <yaw> <pitch>`: in Carpet 26.1 that form applied the angles swapped in
// our first take (yaw ended up near the pitch value), while `look at` uses vanilla lookAt.
// The point always has decimals, so Minecraft does not snap it to a block centre.
_look(actor, p, yaw, pitch) -> (
    yaw = _wrap(yaw);
    pitch = max(-89.9, min(89.9, pitch));
    [x, y, z] = query(p, 'pos');
    ey = y + query(p, 'eye_height');
    h = 10 * cos(pitch);
    _cmd(actor, str('look at %.4f %.4f %.4f', x - h * sin(yaw), ey - 10 * sin(pitch), z + h * cos(yaw)));
    modify(p, 'head_yaw', yaw)
);

// ---------------------------------------------------------------------------------------------
// Utilities

global_next_id = 0;

_start(actor, task) -> (
    if(has(global_tasks, actor), _cmd(actor, 'move'));
    global_next_id = global_next_id + 1;
    task:'id' = global_next_id;
    task:'missing' = 0;
    global_tasks:actor = task
);

_cmd(actor, rest) -> run('player ' + actor + ' ' + rest);

_wrap(angle) -> ((angle + 180) % 360) - 180;

_dist(x, z, tx, tz) -> sqrt((tx - x) * (tx - x) + (tz - z) * (tz - z));

_speed(task, x, z) -> (
    last = task:'last';
    if(last == null, 0, _dist(last:0, last:2, x, z))
);

_player_names() -> (
    names = {'Steve', 'Alex'};
    for(player('all'), names += query(_, 'name'));
    keys(names)
);
