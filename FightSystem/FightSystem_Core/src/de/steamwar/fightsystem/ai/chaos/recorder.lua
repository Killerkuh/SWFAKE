event(events.PlaceBlock, function(e)
    if storage.player.get("recording") then
        pos = {math.floor(e.x), math.floor(e.y) - 100, math.floor(e.z)}
        storage.player.get("recordingPos")[storage.player.get("recordingCount")] = pos
        storage.player.set("recordingCount", storage.player.get("recordingCount") + 1)
    end
end)

command("recorder", function(args)
    if storage.player.get("recording") then
        storage.player.set("recording", false)
        storage.player.set("recordingCount", 0)
        print("private static final Vector[] positions = new Vector[] {")
        for k, v in pairs(storage.player.get("recordingPos")) do
            print("new Vector(" .. v[1] .. ", " .. v[2] .. ", " .. v[3] .. "),")
        end
        print("};")
        print("Stopped recording")
    else
        storage.player.set("recording", true)
        storage.player.set("recordingCount", 0)
        storage.player.set("recordingPos", {})
        print("Started recording")
    end
end)