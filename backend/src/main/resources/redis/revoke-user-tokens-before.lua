local key = KEYS[1]
local newRaw = ARGV[1]
local newTs = tonumber(newRaw)
local newTtlMs = tonumber(ARGV[2])

local currentRaw = redis.call('GET', key)
local currentTs = currentRaw and tonumber(currentRaw) or nil
local currentTtlMs = redis.call('PTTL', key)

local targetRaw = newRaw
if currentTs and currentTs > newTs then
    targetRaw = currentRaw
end

local targetTtlMs = newTtlMs
if currentTtlMs and currentTtlMs > newTtlMs then
    targetTtlMs = currentTtlMs
end

redis.call('SET', key, targetRaw, 'PX', targetTtlMs)
return 1