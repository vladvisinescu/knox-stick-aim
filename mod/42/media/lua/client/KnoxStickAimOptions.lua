require "PZAPI/ModOptions"

local options = PZAPI.ModOptions:create("KnoxStickAimPrototype", "Knox Stick Aim")
local response = options:addSlider("sensitivity", "Right-stick sensitivity", 25, 100, 5, 25,
    "Lower values slow small movements. Center the stick to ease back toward your character.")
local assist = options:addSlider("assist", "Aim assist strength", 0, 85, 5, 55,
    "Gently pulls the crosshair toward visible zombies when you aim near them. Set to 0 for manual aim.")
local headBias = options:addTickBox("headBias", "Assist toward the head", false,
    "Biases the aiming point higher on standing zombies. Shots use the game's normal ballistics.")
local scale = options:addSlider("crosshairSize", "Crosshair size", 75, 175, 5, 100)
local hitMarker = options:addTickBox("hitMarker", "Show hit marker", true)

local function apply()
    if KnoxStickAim then
        KnoxStickAim.configure(response:getValue(), assist:getValue(), headBias:getValue(),
            scale:getValue(), hitMarker:getValue())
    end
end

options.apply = apply
Events.OnGameStart.Add(apply)
Events.OnHitZombie.Add(function(zombie, attacker, bodyPart, weapon)
    if KnoxStickAim then KnoxStickAim.onHit(attacker, weapon) end
end)
