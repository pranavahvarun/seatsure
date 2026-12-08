-- Token bucket rate limiter, executed atomically inside Redis.
-- KEYS[1] = bucket key, ARGV[1] = capacity, ARGV[2] = refill rate (tokens/second)
-- Returns {allowed (1/0), tokens left (rounded down)}
local key      = KEYS[1]
local capacity = tonumber(ARGV[1])
local rate     = tonumber(ARGV[2])

local t   = redis.call('TIME')                       -- Redis clock, same for every app instance
local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)

local data   = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(data[1])
local ts     = tonumber(data[2])
if tokens == nil then
  tokens = capacity
  ts = now
end

-- refill for the time that passed, never above capacity
tokens = math.min(capacity, tokens + (math.max(0, now - ts) * rate / 1000))

local allowed = 0
if tokens >= 1 then
  tokens = tokens - 1
  allowed = 1
end

redis.call('HSET', key, 'tokens', tokens, 'ts', now)
redis.call('PEXPIRE', key, math.ceil(capacity / rate * 1000) + 1000)   -- idle buckets disappear
return { allowed, math.floor(tokens) }
