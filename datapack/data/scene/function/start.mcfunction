# Staged scene "meet at the base": the whole timeline, run once with /function scene:start.
# Needs Carpet and the stage app loaded (/script load stage). Built for a superflat world
# (ground at y=-60) around 0 0; change set.mcfunction and the coordinates below for other worlds.
#
# Beats are scheduled from here, relative to this function (20 ticks = 1 s). Each beat is its own
# function so a take can be re-timed by changing one number.

function scene:set

# Actors: fake players named after real Minecraft accounts (that account's skin is used).
player Steve spawn at -16 -60 -6 facing -120 5 in minecraft:overworld in survival
player Alex spawn at -9 -60 13 facing 160 10 in minecraft:overworld in survival

schedule function scene:gear 15t
schedule function scene:walk 40t
schedule function scene:greet 120t
schedule function scene:meet 160t
schedule function scene:talk 180t
schedule function scene:reply 210t
schedule function scene:admire 240t
schedule function scene:end 300t
