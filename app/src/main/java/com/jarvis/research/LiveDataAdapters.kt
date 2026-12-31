package com.jarvis.research

class SportsAdapter : LiveDataAdapter {
    override val domain = "sports"
    override suspend fun fetch(key: String) = LiveFact(domain, key, "live score pending", System.currentTimeMillis(), 60_000)
}
class CommoditiesAdapter : LiveDataAdapter {
    override val domain = "commodities"
    override suspend fun fetch(key: String) = LiveFact(domain, key, "live price pending", System.currentTimeMillis(), 60_000)
}
class StocksAdapter : LiveDataAdapter {
    override val domain = "stocks"
    override suspend fun fetch(key: String) = LiveFact(domain, key, "live quote pending", System.currentTimeMillis(), 60_000)
}
class WeatherAdapter : LiveDataAdapter {
    override val domain = "weather"
    override suspend fun fetch(key: String) = LiveFact(domain, key, "live weather pending", System.currentTimeMillis(), 600_000)
}
class NewsAdapter : LiveDataAdapter {
    override val domain = "news"
    override suspend fun fetch(key: String) = LiveFact(domain, key, "live news pending", System.currentTimeMillis(), 300_000)
}
class ProductPricingAdapter : LiveDataAdapter {
    override val domain = "pricing"
    override suspend fun fetch(key: String) = LiveFact(domain, key, "live price pending", System.currentTimeMillis(), 900_000)
}
