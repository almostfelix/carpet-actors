# The set, on superflat grass (ground at y=-60): a starter house with its door towards the actors'
# marks, a bump on Steve's path, trees and flowers. "Base" is an invisible marker to film around.
time set 3000
fill -22 -60 -14 18 -54 16 minecraft:air
fill -22 -53 -14 18 -47 16 minecraft:air
fill -22 -61 -14 18 -61 16 minecraft:grass_block
kill @e[type=minecraft:armor_stand,name=Base]
kill @e[type=minecraft:item,x=0,y=-60,z=0,distance=..40]
summon minecraft:armor_stand 7 -60 0 {CustomName:"Base",Invisible:1b,Marker:1b}

# House: cobblestone floor, oak walls with log corners, windows, spruce roof.
fill 4 -61 -3 10 -61 3 minecraft:cobblestone
fill 4 -60 -3 10 -58 3 minecraft:oak_planks
fill 5 -60 -2 9 -58 2 minecraft:air
fill 4 -60 -3 4 -58 -3 minecraft:oak_log
fill 4 -60 3 4 -58 3 minecraft:oak_log
fill 10 -60 -3 10 -58 -3 minecraft:oak_log
fill 10 -60 3 10 -58 3 minecraft:oak_log
fill 6 -59 -3 8 -59 -3 minecraft:glass_pane
fill 6 -59 3 8 -59 3 minecraft:glass_pane
fill 10 -59 -1 10 -59 1 minecraft:glass_pane
fill 4 -60 0 4 -59 0 minecraft:air
fill 4 -57 -2 4 -57 2 minecraft:oak_planks
fill 10 -57 -2 10 -57 2 minecraft:oak_planks
fill 4 -56 -1 4 -56 1 minecraft:oak_planks
fill 10 -56 -1 10 -56 1 minecraft:oak_planks
setblock 4 -55 0 minecraft:oak_planks
setblock 10 -55 0 minecraft:oak_planks
fill 3 -58 -4 11 -58 -4 minecraft:spruce_stairs[facing=south]
fill 3 -57 -3 11 -57 -3 minecraft:spruce_stairs[facing=south]
fill 3 -56 -2 11 -56 -2 minecraft:spruce_stairs[facing=south]
fill 3 -55 -1 11 -55 -1 minecraft:spruce_stairs[facing=south]
fill 3 -58 4 11 -58 4 minecraft:spruce_stairs[facing=north]
fill 3 -57 3 11 -57 3 minecraft:spruce_stairs[facing=north]
fill 3 -56 2 11 -56 2 minecraft:spruce_stairs[facing=north]
fill 3 -55 1 11 -55 1 minecraft:spruce_stairs[facing=north]
fill 3 -54 0 11 -54 0 minecraft:spruce_slab
setblock 3 -59 -1 minecraft:wall_torch[facing=west]
setblock 3 -59 1 minecraft:wall_torch[facing=west]
setblock 9 -60 -2 minecraft:crafting_table
setblock 8 -60 -2 minecraft:furnace[facing=south]
setblock 9 -60 2 minecraft:chest[facing=west]
setblock 6 -60 2 minecraft:torch

# Outside: a trodden path to the door, a bump on Steve's way, trees, flowers. The trees grow a bit
# different every time, so they stand clear of where the actors go: takes stay repeatable.
fill 0 -61 -1 3 -61 1 minecraft:coarse_dirt
fill -5 -61 0 -1 -61 1 minecraft:coarse_dirt
fill -8 -61 1 -6 -61 2 minecraft:coarse_dirt
fill -8 -60 -6 -5 -60 -2 minecraft:grass_block
place feature minecraft:oak -11 -60 -10
place feature minecraft:oak 16 -60 -10
place feature minecraft:birch -16 -60 3
place feature minecraft:oak 16 -60 13
setblock -2 -60 -4 minecraft:poppy
setblock -3 -60 -6 minecraft:dandelion
setblock 1 -60 -6 minecraft:short_grass
setblock 2 -60 -7 minecraft:short_grass
setblock -7 -59 -5 minecraft:short_grass
setblock -9 -60 6 minecraft:short_grass
setblock -10 -60 7 minecraft:oxeye_daisy
setblock 0 -60 8 minecraft:short_grass
setblock 1 -60 9 minecraft:poppy
setblock 7 -60 6 minecraft:short_grass
setblock 8 -60 -6 minecraft:cornflower
setblock 12 -60 5 minecraft:short_grass
