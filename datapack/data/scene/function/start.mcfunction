# Staged scene "meet at the base": the whole timeline, run once with /function scene:start.
# Needs Carpet and the stage app loaded (/script load stage). Built for a superflat world
# (ground at y=-60) around 0 0; change set.mcfunction and the coordinates below for other worlds.
#
# Beats are scheduled from here, relative to this function (20 ticks = 1 s). Each beat is its own
# function so a take can be re-timed by changing one number. In between, actors look around, step
# about and fidget by themselves.

function scene:set

# The same take number gives the same performance; try others until you like one.
script in stage run take(1)

# Worth looking at: the actors do so by themselves while they talk and when they run past.
script in stage run add_poi('house', [7, -57, 0], 3)

# Actors: fake players named after real Minecraft accounts (that account's skin is used).
player Steve spawn at -16 -60 -6 facing -120 5 in minecraft:overworld in survival
player Alex spawn at -9 -60 13 facing 160 10 in minecraft:overworld in survival

schedule function scene:gear 15t
schedule function scene:walk 40t
schedule function scene:greet 128t
schedule function scene:meet 158t
schedule function scene:talk 185t
schedule function scene:reply 235t
schedule function scene:admire 255t
schedule function scene:tour 290t
schedule function scene:end 440t
