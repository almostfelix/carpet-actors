# The set: a hollow gold "base" with a labelled armor stand, and a 1-block step on Steve's path.
fill 4 -60 -2 8 -55 2 minecraft:gold_block hollow
kill @e[type=minecraft:armor_stand,name=Base]
summon minecraft:armor_stand 6 -60 0 {CustomName:"Base",CustomNameVisible:1b}
fill -7 -60 -5 -5 -60 -3 minecraft:stone
