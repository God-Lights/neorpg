-- Mining stone now and then turns up an apple.
local mined = 0

neorpg.on("join", function(name)
    player.notice(name, "Lucky Stone is on: every stone might hide a snack.")
end)

neorpg.on("break", function(name, x, y, z, tile)
    if tile ~= "core:stone" then
        return
    end
    mined = mined + 1
    -- The first stone always pays, then every fifth.
    if mined % 5 == 1 then
        player.give(name, "core:apple", 1)
        player.notice(name, "A lucky stone! You found an apple.")
    end
end)
