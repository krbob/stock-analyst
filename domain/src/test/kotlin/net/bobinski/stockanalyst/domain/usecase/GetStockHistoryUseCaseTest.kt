package net.bobinski.stockanalyst.domain.usecase

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import net.bobinski.stockanalyst.core.time.MutableCurrentTimeProvider
import net.bobinski.stockanalyst.domain.error.BackendDataException
import net.bobinski.stockanalyst.domain.model.BasicInfo
import net.bobinski.stockanalyst.domain.model.DataStatus
import net.bobinski.stockanalyst.domain.model.MarketDataSource
import net.bobinski.stockanalyst.domain.model.HistoricalPrice
import net.bobinski.stockanalyst.domain.model.HistoryPartialReason
import net.bobinski.stockanalyst.domain.provider.StockDataProvider
import net.bobinski.stockanalyst.domain.provider.StockDataProvider.Interval
import net.bobinski.stockanalyst.domain.provider.StockDataProvider.Period
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class GetStockHistoryUseCaseTest {

    private val stockDataProvider = mockk<StockDataProvider>()
    private val timeProvider = MutableCurrentTimeProvider(LocalDate(2024, 6, 15))
    private val useCase = GetStockHistoryUseCase(stockDataProvider = stockDataProvider, currentTimeProvider = timeProvider)

    @Test
    fun `returns stock history for valid symbol and period`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 2), 185.0),
            historicalPrice(LocalDate(2024, 6, 15), 210.0)
        )

        val result = useCase("AAPL", Period._1y)

        assertEquals("AAPL", result.symbol)
        assertEquals("Apple Inc.", result.name)
        assertEquals("1y", result.period)
        assertEquals(2, result.prices.size)
        assertEquals(MarketDataSource.YAHOO_FINANCE, result.provenance.source)
        assertEquals(DataStatus.FRESH, result.provenance.status)
        assertEquals(LocalDate(2024, 1, 2), result.provenance.coverageFrom)
        assertEquals(LocalDate(2024, 6, 15), result.provenance.coverageTo)
    }

    @Test
    fun `returns prices sorted by date ascending`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1mo, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 210.0),
            historicalPrice(LocalDate(2024, 6, 1), 200.0),
            historicalPrice(LocalDate(2024, 6, 10), 205.0)
        )

        val result = useCase("AAPL", Period._1mo)

        assertEquals(LocalDate(2024, 6, 1), result.prices[0].date)
        assertEquals(LocalDate(2024, 6, 10), result.prices[1].date)
        assertEquals(LocalDate(2024, 6, 15), result.prices[2].date)
    }

    @Test
    fun `throws BackendDataException for unknown symbol`() = runTest {
        coEvery { stockDataProvider.getInfo("INVALID") } returns BasicInfo(
            name = null, price = null, peRatio = null, pbRatio = null, eps = null, roe = null,
            marketCap = null, recommendation = null, analystCount = null,
            fiftyTwoWeekHigh = null, fiftyTwoWeekLow = null, beta = null, sector = null,
            industry = null, earningsDate = null, dividendRate = null,
            trailingAnnualDividendRate = null
        )
        coEvery { stockDataProvider.getHistory("INVALID", Period._1y, Interval.DAILY) } returns emptyList()

        val exception = assertThrows<BackendDataException> { useCase("INVALID", Period._1y) }
        assertTrue(exception.message!!.contains("Unknown symbol"))
    }

    @Test
    fun `throws BackendDataException when history is empty`() = runTest {
        coEvery { stockDataProvider.getInfo("NODATA") } returns basicInfo("No Data Corp")
        coEvery { stockDataProvider.getHistory("NODATA", Period._1y, Interval.DAILY) } returns emptyList()

        val exception = assertThrows<BackendDataException> { useCase("NODATA", Period._1y) }
        assertTrue(exception.message!!.contains("Missing history"))
    }

    @Test
    fun `uses correct period value in response`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5d, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 10), 205.0)
        )

        val result = useCase("AAPL", Period._5d)

        assertEquals("5d", result.period)
    }

    @Test
    fun `propagates BackendDataException from provider`() = runTest {
        coEvery { stockDataProvider.getInfo("FAIL") } returns basicInfo("Fail Corp")
        coEvery { stockDataProvider.getHistory("FAIL", Period._1y, Interval.DAILY) } throws
            BackendDataException.backendError("FAIL")

        assertThrows<BackendDataException> { useCase("FAIL", Period._1y) }
    }

    @Test
    fun `uses daily interval when explicitly overridden for 5y period`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 210.0)
        )

        val result = useCase("AAPL", Period._5y, Interval.DAILY)

        assertEquals("5y", result.period)
        assertEquals(1, result.prices.size)
    }

    @Test
    fun `uses weekly interval for 5y period`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5y, Interval.WEEKLY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 210.0)
        )

        val result = useCase("AAPL", Period._5y)

        assertEquals("5y", result.period)
        assertEquals(1, result.prices.size)
    }

    @Test
    fun `uses monthly interval for max period`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period.max, Interval.MONTHLY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 210.0)
        )

        val result = useCase("AAPL", Period.max)

        assertEquals("max", result.period)
        assertEquals(1, result.prices.size)
    }

    @Test
    fun `max history indicators tolerate a Yahoo close below the reported monthly low`() = runTest {
        val prices = (0 until 90).map { index ->
            historicalPrice(LocalDate(2019, 7, 1).plus(index, DateTimeUnit.MONTH), 80.0 + index)
        }.toMutableList()
        // VWRA.L January 2020, as returned by Yahoo in the max/monthly history.
        prices[6] = HistoricalPrice(
            date = LocalDate(2020, 1, 1),
            open = 86.70999908447266,
            close = 85.11499786376953,
            low = 85.12999725341797,
            high = 88.55000305175781,
            volume = 157139L,
            dividend = 0.0
        )
        coEvery { stockDataProvider.getInfo("VWRA.L") } returns basicInfo("Vanguard FTSE All-World")
        coEvery { stockDataProvider.getHistory("VWRA.L", Period.max, Interval.MONTHLY) } returns prices

        val result = useCase(
            "VWRA.L", Period.max,
            indicators = setOf("sma50", "sma200", "ema50", "ema200", "bb", "rsi", "macd")
        )

        assertEquals(prices, result.prices, "Indicator calculation must preserve the returned source candles")
        val indicators = checkNotNull(result.indicators)
        assertEquals(41, indicators.sma50!!.size)
        assertEquals(40, indicators.ema50!!.size) // TA4J leaves the first 50 EMA bars unstable.
        assertTrue(indicators.sma200!!.isEmpty())
        assertTrue(indicators.ema200!!.isEmpty())
        assertEquals(71, indicators.bb!!.size)
        assertEquals(76, indicators.rsi!!.size) // RSI needs 14 price changes before its first value.
        assertEquals(57, indicators.macd!!.size)
        assertEquals(prices.takeLast(41).map { it.date }, indicators.sma50.map { it.date })
        assertEquals(prices.takeLast(50).map { it.close }.average(), indicators.sma50.last().value, 1e-10)
    }

    @Test
    fun `one minute indicators keep a supported five session fetch range`() = runTest {
        val date = LocalDate(2024, 6, 14)
        val start = java.time.Instant.parse("2024-06-14T13:30:00Z").epochSecond
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5d, Interval._1m) } returns
            (0 until 210).map { intradayPrice(date, 100.0 + it, start + it * 60) }

        val result = useCase("AAPL", Period._5d, Interval._1m, indicators = setOf("rsi", "sma200"))

        assertEquals("5d", result.period)
        assertEquals(210, result.prices.size)
        val indicators = checkNotNull(result.indicators)
        assertTrue(indicators.rsi!!.isNotEmpty())
        assertTrue(indicators.sma200!!.isNotEmpty())
    }

    @Test
    fun `indicator warmup preserves five market sessions across a weekend`() = runTest {
        timeProvider.setDate(LocalDate(2024, 6, 17))
        val dates = listOf(7, 10, 11, 12, 13, 14, 17).map { LocalDate(2024, 6, it) }
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1mo, Interval._15m) } returns
            dates.flatMap { date ->
                val start = java.time.Instant.parse("${date}T13:30:00Z").epochSecond
                (0 until 26).map { intradayPrice(date, 100.0 + it, start + it * 900) }
            }

        val result = useCase("AAPL", Period._5d, Interval._15m, indicators = setOf("rsi"))

        assertEquals(dates.takeLast(5), result.prices.map { it.date }.distinct())
        assertEquals(130, result.prices.size)
    }

    @Test
    fun `uses intraday interval when specified`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1d, Interval._5m) } returns listOf(
            intradayPrice(LocalDate(2024, 6, 15), 210.0, 1718451000L),
            intradayPrice(LocalDate(2024, 6, 15), 211.0, 1718451300L)
        )

        val result = useCase("AAPL", Period._1d, Interval._5m)

        assertEquals("1d", result.period)
        assertEquals("5m", result.interval)
        assertEquals(2, result.prices.size)
        assertEquals(1718451000L, result.prices[0].timestamp)
        assertEquals(1718451300L, result.prices[1].timestamp)
    }

    @Test
    fun `sorts intraday prices by timestamp`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1d, Interval._5m) } returns listOf(
            intradayPrice(LocalDate(2024, 6, 15), 212.0, 1718451600L),
            intradayPrice(LocalDate(2024, 6, 15), 210.0, 1718451000L),
            intradayPrice(LocalDate(2024, 6, 15), 211.0, 1718451300L)
        )

        val result = useCase("AAPL", Period._1d, Interval._5m)

        assertEquals(1718451000L, result.prices[0].timestamp)
        assertEquals(1718451300L, result.prices[1].timestamp)
        assertEquals(1718451600L, result.prices[2].timestamp)
    }

    @Test
    fun `converts prices when currency is specified`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 2), 100.0),
            historicalPrice(LocalDate(2024, 6, 15), 200.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1y) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 1), 0.9),
            historicalPrice(LocalDate(2024, 6, 14), 0.95)
        )

        val result = useCase("AAPL", Period._1y, currency = "EUR")

        assertEquals("EUR", result.currency)
        assertEquals(90.0, result.prices[0].close, 0.01) // 100 * 0.9
        assertEquals(190.0, result.prices[1].close, 0.01) // 200 * 0.95
    }

    @Test
    fun `converts one day history before market open using that sessions FX rate`() = runTest {
        timeProvider.setDate(LocalDate(2024, 6, 17))
        coEvery { stockDataProvider.getInfo("VWRA.L") } returns basicInfo("Vanguard", currency = "USD")
        coEvery { stockDataProvider.getHistory("VWRA.L", Period._1d, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 14), 100.0, dividend = 0.5)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "PLN") } returns "PLN=X"
        coEvery { stockDataProvider.getHistory("PLN=X", Period._5d) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 13), 3.9),
            historicalPrice(LocalDate(2024, 6, 14), 4.0),
            historicalPrice(LocalDate(2024, 6, 17), 4.5)
        )

        val result = useCase("VWRA.L", Period._1d, currency = "PLN")

        assertEquals("1d", result.period)
        assertEquals(LocalDate(2024, 6, 14), result.prices.single().date)
        assertEquals(400.0, result.prices.single().close)
        assertEquals(2.0, result.prices.single().dividend)
        assertEquals(DataStatus.FRESH, result.provenance.status)
    }

    @Test
    fun `one day conversion still rejects FX exclusively after the stock session`() = runTest {
        coEvery { stockDataProvider.getInfo("VWRA.L") } returns basicInfo("Vanguard", currency = "USD")
        coEvery { stockDataProvider.getHistory("VWRA.L", Period._1d, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 14), 100.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "PLN") } returns "PLN=X"
        coEvery { stockDataProvider.getHistory("PLN=X", Period._5d) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 4.5)
        )

        val error = assertThrows<BackendDataException> {
            useCase("VWRA.L", Period._1d, currency = "PLN")
        }

        assertEquals(BackendDataException.Reason.INSUFFICIENT_DATA, error.reason)
    }

    @Test
    fun `skips conversion when currency matches native`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 200.0)
        )

        val result = useCase("AAPL", Period._1y, currency = "USD")

        assertEquals("USD", result.currency)
        assertEquals(200.0, result.prices[0].close)
    }

    @Test
    fun `returns native currency when no currency specified`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 200.0)
        )

        val result = useCase("AAPL", Period._1y)

        assertEquals("USD", result.currency)
        assertEquals(200.0, result.prices[0].close)
    }

    @Test
    fun `keeps yfinance repaired GBX candles and dividends in major GBP units`() = runTest {
        coEvery { stockDataProvider.getInfo("LSEG.L") } returns basicInfo(
            "London Stock Exchange Group",
            currency = "GBX"
        )
        coEvery { stockDataProvider.getHistory("LSEG.L", Period._1y, Interval.DAILY) } returns listOf(
            HistoricalPrice(
                date = LocalDate(2024, 6, 15),
                open = 89.07,
                close = 89.08,
                low = 89.06,
                high = 89.09,
                volume = 1_000_000L,
                dividend = 1.03
            )
        )

        val result = useCase("LSEG.L", Period._1y)

        val price = result.prices.single()
        assertEquals("GBP", result.currency)
        assertEquals(89.07, price.open)
        assertEquals(89.08, price.close)
        assertEquals(89.06, price.low)
        assertEquals(89.09, price.high)
        assertEquals(1.03, price.dividend)
    }

    @Test
    fun `throws when requested currency cannot be resolved without native currency`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = null)
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 200.0)
        )

        val exception = assertThrows<BackendDataException> {
            useCase("AAPL", Period._1y, currency = "EUR")
        }

        assertEquals(BackendDataException.Reason.INSUFFICIENT_DATA, exception.reason)
        assertTrue(exception.message!!.contains("Currency conversion is unavailable"))
    }

    @Test
    fun `trims history to conversion overlap when conversion starts later`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2023, 6, 15), 150.0),
            historicalPrice(LocalDate(2024, 1, 2), 100.0),
            historicalPrice(LocalDate(2024, 6, 15), 200.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1y) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 1), 0.9),
            historicalPrice(LocalDate(2024, 6, 14), 0.95)
        )

        val result = useCase("AAPL", Period._1y, currency = "EUR")

        // Price from 2023-06-15 should be excluded (before conversion start)
        assertEquals(2, result.prices.size)
        assertEquals(LocalDate(2024, 1, 2), result.prices[0].date)
        assertEquals(DataStatus.PARTIAL, result.provenance.status)
    }

    @Test
    fun `throws when no overlap between stock and conversion history`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2023, 1, 2), 100.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1y) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 1), 0.9)
        )

        val exception = assertThrows<BackendDataException> {
            useCase("AAPL", Period._1y, currency = "EUR")
        }
        assertEquals(BackendDataException.Reason.INSUFFICIENT_DATA, exception.reason)
    }

    @Test
    fun `throws when conversion history is empty`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 15), 200.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "XYZ") } returns "XYZ=X"
        coEvery { stockDataProvider.getHistory("XYZ=X", Period._1y) } returns emptyList()

        assertThrows<BackendDataException> { useCase("AAPL", Period._1y, currency = "XYZ") }
    }

    @Test
    fun `intraday history requests intraday FX and does not use a later candle rate`() = runTest {
        val date = LocalDate(2024, 6, 14)
        val start = java.time.Instant.parse("2024-06-14T13:30:00Z").epochSecond
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple", currency = "USD")
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("AAPL", Period._5d, Interval._15m) } returns listOf(
            intradayPrice(date, 10.0, start), intradayPrice(date, 10.0, start + 900)
        )
        coEvery { stockDataProvider.getHistory("EUR=X", Period._5d, Interval._15m) } returns listOf(
            intradayPrice(date, 2.0, start), intradayPrice(date, 3.0, start + 900)
        )

        val result = useCase("AAPL", Period._5d, interval = Interval._15m, currency = "EUR")

        assertEquals(listOf(20.0, 30.0), result.prices.map { it.close })
        assertEquals(DataStatus.FRESH, result.provenance.status)
    }

    @Test
    fun `stale FX removes uncovered dates and marks history partial`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple", currency = "USD")
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("AAPL", Period._1y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 3), 100.0), historicalPrice(LocalDate(2024, 6, 15), 110.0)
        )
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1y) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 3), 2.0)
        )

        val result = useCase("AAPL", Period._1y, currency = "EUR")

        assertEquals(listOf(200.0), result.prices.map { it.close })
        assertEquals(DataStatus.PARTIAL, result.provenance.status)
        assertEquals(HistoryPartialReason.FX_COVERAGE, result.partialReason)
    }

    @Test
    fun `injects daily dividends into weekly bars`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5y, Interval.WEEKLY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 3), 200.0),
            historicalPrice(LocalDate(2024, 6, 10), 210.0)
        )
        coEvery { stockDataProvider.getHistory("AAPL", Period._5y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 3), 198.0),
            historicalPrice(LocalDate(2024, 6, 10), 205.0, dividend = 0.25),
            historicalPrice(LocalDate(2024, 6, 14), 210.0)
        )

        val result = useCase("AAPL", Period._5y, dividends = true)

        assertEquals(0.0, result.prices[0].dividend)
        assertEquals(0.25, result.prices[1].dividend, 0.001)
    }

    @Test
    fun `does not carry dividends from FX-trimmed weekly bars into bounded range`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1mo, Interval.WEEKLY) } returns listOf(
            historicalPrice(LocalDate(2024, 5, 17), 100.0),
            historicalPrice(LocalDate(2024, 5, 24), 101.0),
            historicalPrice(LocalDate(2024, 5, 31), 102.0),
            historicalPrice(LocalDate(2024, 6, 7), 103.0),
            historicalPrice(LocalDate(2024, 6, 14), 104.0)
        )
        coEvery { stockDataProvider.getHistory("AAPL", Period._1mo, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 5, 22), 100.0, dividend = 0.5),
            historicalPrice(LocalDate(2024, 5, 30), 101.0, dividend = 0.25),
            historicalPrice(LocalDate(2024, 6, 5), 102.0, dividend = 0.1)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1mo) } returns listOf(
            historicalPrice(LocalDate(2024, 5, 28), 2.0),
            historicalPrice(LocalDate(2024, 6, 6), 3.0),
            historicalPrice(LocalDate(2024, 6, 14), 3.0)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period._1y,
            interval = Interval.WEEKLY,
            currency = "EUR",
            dividends = true,
            requestedFrom = LocalDate(2024, 5, 31),
            requestedTo = LocalDate(2024, 6, 14)
        )

        assertEquals(
            listOf(LocalDate(2024, 5, 31), LocalDate(2024, 6, 7), LocalDate(2024, 6, 14)),
            result.prices.map { it.date }
        )
        assertEquals(0.2, result.prices[0].dividend, 0.001)
        assertEquals(0.0, result.prices[1].dividend, 0.001)
        assertEquals(0.0, result.prices[2].dividend, 0.001)
        assertEquals(DataStatus.FRESH, result.provenance.status)
    }

    @Test
    fun `fills missing weekly payouts alongside existing actions including final week`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5y, Interval.WEEKLY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 3), 100.0, dividend = 0.2),
            historicalPrice(LocalDate(2024, 6, 10), 100.0),
            historicalPrice(LocalDate(2024, 6, 17), 100.0)
        )
        coEvery { stockDataProvider.getHistory("AAPL", Period._5y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 5), 100.0, dividend = 0.2),
            historicalPrice(LocalDate(2024, 6, 13), 100.0, dividend = 0.3),
            historicalPrice(LocalDate(2024, 6, 17), 100.0, dividend = 0.4),
            historicalPrice(LocalDate(2024, 6, 21), 100.0, dividend = 0.5),
            historicalPrice(LocalDate(2024, 6, 24), 100.0, dividend = 0.6)
        )

        val result = useCase("AAPL", Period._5y, dividends = true)

        assertEquals(listOf(0.2, 0.3, 0.9), result.prices.map { it.dividend })
    }

    @Test
    fun `monthly dividend fallback respects calendar boundaries and missing periods`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period.max, Interval.MONTHLY) } returns listOf(
            historicalPrice(LocalDate(2024, 2, 1), 100.0),
            historicalPrice(LocalDate(2024, 4, 1), 100.0)
        )
        coEvery { stockDataProvider.getHistory("AAPL", Period.max, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 31), 100.0, dividend = 1.0),
            historicalPrice(LocalDate(2024, 2, 29), 100.0, dividend = 0.2),
            historicalPrice(LocalDate(2024, 3, 1), 100.0, dividend = 0.3),
            historicalPrice(LocalDate(2024, 4, 30), 100.0, dividend = 0.4)
        )

        val result = useCase("AAPL", Period.max, dividends = true)

        assertEquals(listOf(0.2, 0.4), result.prices.map { it.dividend })
    }

    @Test
    fun `does not double-count dividends already present in weekly bars`() = runTest {
        // yfinance now reports the dividend on the period-start bar (6/15) itself. Injecting the
        // same payout from daily data would add a second copy on the next bar (6/22).
        coEvery { stockDataProvider.getInfo("VWRD.L") } returns basicInfo("Vanguard FTSE All-World")
        coEvery { stockDataProvider.getHistory("VWRD.L", Period._5y, Interval.WEEKLY) } returns listOf(
            historicalPrice(LocalDate(2026, 6, 8), 100.0),
            historicalPrice(LocalDate(2026, 6, 15), 101.0, dividend = 0.9055),
            historicalPrice(LocalDate(2026, 6, 22), 102.0)
        )
        coEvery { stockDataProvider.getHistory("VWRD.L", Period._5y, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2026, 6, 18), 101.5, dividend = 0.9055)
        )

        val result = useCase("VWRD.L", Period._5y, dividends = true)

        assertEquals(1, result.prices.count { it.dividend > 0 })
        assertEquals(0.9055, result.prices.first { it.date == LocalDate(2026, 6, 15) }.dividend, 0.001)
        assertEquals(0.0, result.prices.first { it.date == LocalDate(2026, 6, 22) }.dividend, 0.001)
    }

    @Test
    fun `selects minimal fetch period and trims to requested range`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period.ytd, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2023, 12, 31), 180.0),
            historicalPrice(LocalDate(2024, 1, 2), 185.0),
            historicalPrice(LocalDate(2024, 3, 1), 195.0),
            historicalPrice(LocalDate(2024, 6, 15), 210.0)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period._1mo,
            requestedFrom = LocalDate(2024, 1, 2),
            requestedTo = LocalDate(2024, 3, 1)
        )

        assertEquals("ytd", result.period)
        assertEquals(LocalDate(2024, 1, 2), result.requestedFrom)
        assertEquals(LocalDate(2024, 3, 1), result.requestedTo)
        assertEquals(listOf(LocalDate(2024, 1, 2), LocalDate(2024, 3, 1)), result.prices.map { it.date })
        assertEquals(DataStatus.FRESH, result.provenance.status)
    }

    @Test
    fun `trims converted history to requested range`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1mo, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 2), 100.0),
            historicalPrice(LocalDate(2024, 6, 15), 200.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1mo) } returns listOf(
            historicalPrice(LocalDate(2024, 1, 1), 0.9),
            historicalPrice(LocalDate(2024, 6, 14), 0.95)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period._1y,
            currency = "EUR",
            requestedFrom = LocalDate(2024, 6, 1),
            requestedTo = LocalDate(2024, 6, 15)
        )

        assertEquals(1, result.prices.size)
        assertEquals(LocalDate(2024, 6, 15), result.prices.single().date)
        assertEquals(190.0, result.prices.single().close, 0.01)
    }

    @Test
    fun `keeps fresh status when conversion only trims prices before requested range`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5d, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 5, 31), 99.0),
            historicalPrice(LocalDate(2024, 6, 10), 100.0),
            historicalPrice(LocalDate(2024, 6, 15), 105.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._5d) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 9), 0.9),
            historicalPrice(LocalDate(2024, 6, 15), 0.95)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period._1y,
            currency = "EUR",
            requestedFrom = LocalDate(2024, 6, 10),
            requestedTo = LocalDate(2024, 6, 15)
        )

        assertEquals(listOf(LocalDate(2024, 6, 10), LocalDate(2024, 6, 15)), result.prices.map { it.date })
        assertEquals(DataStatus.FRESH, result.provenance.status)
    }

    @Test
    fun `keeps partial status when conversion trims a price inside requested range`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5d, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 5, 31), 99.0),
            historicalPrice(LocalDate(2024, 6, 10), 100.0),
            historicalPrice(LocalDate(2024, 6, 15), 105.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._5d) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 11), 0.9),
            historicalPrice(LocalDate(2024, 6, 15), 0.95)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period._1y,
            currency = "EUR",
            requestedFrom = LocalDate(2024, 6, 10),
            requestedTo = LocalDate(2024, 6, 15)
        )

        assertEquals(listOf(LocalDate(2024, 6, 15)), result.prices.map { it.date })
        assertEquals(DataStatus.PARTIAL, result.provenance.status)
        assertEquals(HistoryPartialReason.FX_COVERAGE, result.partialReason)
    }

    @Test
    fun `keeps partial status when conversion trims indicator warmup prices`() = runTest {
        val historyStart = LocalDate(2024, 5, 29)
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1mo, Interval.DAILY) } returns
            (0..17).map { offset ->
                historicalPrice(historyStart.plus(offset, DateTimeUnit.DAY), 100.0 + offset)
            }
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1mo) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 5), 0.9),
            historicalPrice(LocalDate(2024, 6, 9), 0.9),
            historicalPrice(LocalDate(2024, 6, 13), 0.9),
            historicalPrice(LocalDate(2024, 6, 15), 0.95)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period._1y,
            indicators = setOf("rsi"),
            currency = "EUR",
            requestedFrom = LocalDate(2024, 6, 14),
            requestedTo = LocalDate(2024, 6, 15)
        )

        assertEquals(listOf(LocalDate(2024, 6, 14), LocalDate(2024, 6, 15)), result.prices.map { it.date })
        assertTrue(result.indicators?.rsi?.isEmpty() == true)
        assertEquals(DataStatus.PARTIAL, result.provenance.status)
        assertEquals(HistoryPartialReason.FX_COVERAGE, result.partialReason)
    }

    @Test
    fun `empty requested day is distinguished from missing currency coverage`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1d, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 14), 100.0)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period.max,
            interval = Interval.DAILY,
            requestedFrom = LocalDate(2024, 6, 15),
            requestedTo = LocalDate(2024, 6, 15)
        )

        assertTrue(result.prices.isEmpty())
        assertEquals(DataStatus.PARTIAL, result.provenance.status)
        assertEquals(HistoryPartialReason.EMPTY_RANGE, result.partialReason)
    }

    @Test
    fun `missing FX remains the cause when conversion removes every requested price`() = runTest {
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._5d, Interval.DAILY) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 10), 100.0),
            historicalPrice(LocalDate(2024, 6, 15), 105.0)
        )
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._5d) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 11), 0.9)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period.max,
            interval = Interval.DAILY,
            currency = "EUR",
            requestedFrom = LocalDate(2024, 6, 10),
            requestedTo = LocalDate(2024, 6, 10)
        )

        assertTrue(result.prices.isEmpty())
        assertEquals(DataStatus.PARTIAL, result.provenance.status)
        assertEquals(HistoryPartialReason.FX_COVERAGE, result.partialReason)
    }

    @Test
    fun `keeps fresh status when conversion trim ends before RSI lookback boundary`() = runTest {
        val historyStart = LocalDate(2024, 5, 31)
        coEvery { stockDataProvider.getInfo("AAPL") } returns basicInfo("Apple Inc.", currency = "USD")
        coEvery { stockDataProvider.getHistory("AAPL", Period._1mo, Interval.DAILY) } returns
            (0..15).map { offset ->
                historicalPrice(historyStart.plus(offset, DateTimeUnit.DAY), 100.0 + offset)
            }
        coEvery { stockDataProvider.resolveConversionSymbol("USD", "EUR") } returns "EUR=X"
        coEvery { stockDataProvider.getHistory("EUR=X", Period._1mo) } returns listOf(
            historicalPrice(LocalDate(2024, 6, 2), 0.9),
            historicalPrice(LocalDate(2024, 6, 6), 0.9),
            historicalPrice(LocalDate(2024, 6, 10), 0.9),
            historicalPrice(LocalDate(2024, 6, 14), 0.9),
            historicalPrice(LocalDate(2024, 6, 15), 0.95)
        )

        val result = useCase(
            symbol = "AAPL",
            period = Period._1y,
            indicators = setOf("rsi"),
            currency = "EUR",
            requestedFrom = LocalDate(2024, 6, 15),
            requestedTo = LocalDate(2024, 6, 15)
        )

        assertEquals(1, result.prices.size)
        assertEquals(DataStatus.FRESH, result.provenance.status)
    }

    private fun basicInfo(name: String, currency: String? = null) = BasicInfo(
        name = name, price = 150.0, peRatio = 25.0, pbRatio = 10.0, eps = 5.0, roe = 0.3,
        marketCap = 1_000_000.0, recommendation = "buy", analystCount = 30,
        fiftyTwoWeekHigh = 200.0, fiftyTwoWeekLow = 120.0, beta = 1.2,
        sector = "Technology", industry = "Consumer Electronics",
        earningsDate = LocalDate(2024, 7, 25),
        dividendRate = 1.0, trailingAnnualDividendRate = 0.96, currency = currency
    )

    private fun historicalPrice(date: LocalDate, close: Double, dividend: Double = 0.0) = HistoricalPrice(
        date = date, open = close - 1, close = close,
        low = close - 2, high = close + 1, volume = 1_000_000L,
        dividend = dividend
    )

    private fun intradayPrice(date: LocalDate, close: Double, timestamp: Long) = HistoricalPrice(
        date = date, open = close - 1, close = close,
        low = close - 2, high = close + 1, volume = 1_000_000L,
        dividend = 0.0, timestamp = timestamp
    )
}
