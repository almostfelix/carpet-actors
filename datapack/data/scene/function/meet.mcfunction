# Both face each other and say hi the way players do: crouching.
script in stage run face('Steve', 'Alex', 12)
script in stage run face('Alex', 'Steve', 12)
script in stage run gesture('Alex', 'crouch')
schedule function scene:crouch_back 18t
