using System.Net;
using System.Net.Http.Headers;
using Xurify.Core;
using Xunit;

namespace Xurify.Tests;

public sealed class DriveRetryTests
{
    const string Secret = "sensitive-fixture-only";
    static readonly DateTimeOffset Now = new(2026, 1, 1, 12, 0, 0, TimeSpan.Zero);
    static readonly Track Fixture = new("audio", "fixture.wav", "folder", "album", "1", 8, "audio/wav");

    sealed class Clock(bool hold = false) : TimeProvider
    {
        public readonly List<TimeSpan> Waits = [];
        public readonly TaskCompletionSource Waiting = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public override DateTimeOffset GetUtcNow() => Now;
        public override ITimer CreateTimer(TimerCallback callback, object? state, TimeSpan dueTime, TimeSpan period)
        {
            Waits.Add(dueTime);
            var timer = TimeProvider.System.CreateTimer(callback, state, hold ? Timeout.InfiniteTimeSpan : TimeSpan.Zero, Timeout.InfiniteTimeSpan);
            Waiting.TrySetResult();
            return timer;
        }
    }

    sealed class Tokens : IDriveAuthorization
    {
        public Task<string> TokenAsync(string account, CancellationToken ct, bool refresh = false)
        {
            Assert.Equal("selected", account);
            Assert.False(refresh);
            ct.ThrowIfCancellationRequested();
            return Task.FromResult("fixture-token");
        }
    }

    sealed class Handler(Func<int, HttpRequestMessage, HttpResponseMessage> act) : HttpMessageHandler
    {
        public int Calls { get; private set; }
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken ct)
        {
            ct.ThrowIfCancellationRequested();
            Assert.Equal(HttpMethod.Get, request.Method);
            Assert.Equal("Bearer", request.Headers.Authorization?.Scheme);
            Assert.Equal("fixture-token", request.Headers.Authorization?.Parameter);
            return Task.FromResult(act(++Calls, request));
        }
    }

    static HttpResponseMessage Folder() => new(HttpStatusCode.OK) {
        Content = new StringContent("""{"id":"root","name":"Test","mimeType":"application/vnd.google-apps.folder","trashed":false}""")
    };
    static HttpResponseMessage Busy(RetryConditionHeaderValue? retry = null)
    {
        var r = new HttpResponseMessage(HttpStatusCode.TooManyRequests);
        r.Headers.RetryAfter = retry;
        return r;
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task FutureHttpDateAndDeltaDelayBeforeRetry(bool date)
    {
        var clock = new Clock();
        var h = new Handler((i, _) => i == 1 ? Busy(date ? new(Now.AddSeconds(7)) : new(TimeSpan.FromSeconds(7))) : Folder());
        using var drive = new Drive(new Tokens(), h, clock);
        Assert.Equal("root", (await drive.Root("selected", default)).Id);
        Assert.Equal(2, h.Calls);
        Assert.Equal(TimeSpan.FromSeconds(7), Assert.Single(clock.Waits));
    }

    [Fact]
    public async Task PastDateIsAlreadyEligible()
    {
        var clock = new Clock();
        var h = new Handler((i, _) => i == 1 ? Busy(new(Now.AddDays(-1))) : Folder());
        using var drive = new Drive(new Tokens(), h, clock);
        await drive.Root("selected", default);
        Assert.Equal(2, h.Calls);
        Assert.All(clock.Waits, w => Assert.Equal(TimeSpan.Zero, w));
    }

    [Fact]
    public async Task ExcessiveServerDelayFailsWithoutSendingAnEarlyRequest()
    {
        var clock = new Clock();
        var h = new Handler((_, _) => Busy(new(Now.AddHours(5))));
        using var drive = new Drive(new Tokens(), h, clock);
        await Assert.ThrowsAsync<IOException>(() => drive.Root("selected", default));
        Assert.Equal(1, h.Calls);
        Assert.Empty(clock.Waits);
    }

    [Fact]
    public async Task ForbiddenDoesNotRefreshOrRetryOrRevealResponseDetails()
    {
        var clock = new Clock();
        var h = new Handler((_, _) => new(HttpStatusCode.Forbidden) { ReasonPhrase = Secret, Content = new StringContent(Secret) });
        using var drive = new Drive(new Tokens(), h, clock);
        var error = await Assert.ThrowsAsync<IOException>(() => drive.Root("selected", default));
        Assert.Contains("403", error.Message);
        Assert.DoesNotContain(Secret, error.ToString());
        Assert.Equal(1, h.Calls);
        Assert.Empty(clock.Waits);
    }

    [Theory]
    [InlineData(HttpRequestError.ConnectionError, 4)]
    [InlineData(HttpRequestError.NameResolutionError, 4)]
    [InlineData(HttpRequestError.SecureConnectionError, 1)]
    public async Task TransportFailureHasABoundAndNoPrivateDetail(HttpRequestError errorKind, int calls)
    {
        var clock = new Clock();
        var h = new Handler((_, _) => throw new HttpRequestException(errorKind, Secret));
        using var drive = new Drive(new Tokens(), h, clock);
        var error = await Assert.ThrowsAsync<IOException>(() => drive.Root("selected", default));
        Assert.DoesNotContain(Secret, error.ToString());
        Assert.Equal(calls, h.Calls);
        Assert.Equal(Enumerable.Range(0, calls - 1).Select(i => TimeSpan.FromSeconds(1 << i)).ToArray(), clock.Waits.ToArray());
    }

    [Fact]
    public async Task RepeatedUnavailableStatusStopsWithoutSleepingAfterFinalAttempt()
    {
        var clock = new Clock();
        var h = new Handler((_, _) => new(HttpStatusCode.ServiceUnavailable));
        using var drive = new Drive(new Tokens(), h, clock);
        var error = await Assert.ThrowsAsync<IOException>(() => drive.Root("selected", default));
        Assert.Contains("503", error.Message);
        Assert.Equal(4, h.Calls);
        Assert.Equal(new[] {TimeSpan.FromSeconds(1), TimeSpan.FromSeconds(2), TimeSpan.FromSeconds(4)}, clock.Waits.ToArray());
    }

    sealed class UnavailableToken : IDriveAuthorization
    {
        public int Calls;
        public Task<string> TokenAsync(string account, CancellationToken ct, bool refresh = false)
        {
            Calls++;
            throw new HttpRequestException(HttpRequestError.ConnectionError, Secret);
        }
    }

    [Fact]
    public async Task TokenExchangeFailureIsRedactedButNotRetried()
    {
        var clock = new Clock();
        var tokens = new UnavailableToken();
        var h = new Handler((_, _) => Folder());
        using var drive = new Drive(tokens, h, clock);
        var error = await Assert.ThrowsAsync<IOException>(() => drive.Root("selected", default));
        Assert.DoesNotContain(Secret, error.ToString());
        Assert.Equal(1, tokens.Calls);
        Assert.Equal(0, h.Calls);
        Assert.Empty(clock.Waits);
    }

    [Fact]
    public async Task CancellationWhileWaitingDoesNotMakeANewRequest()
    {
        using var cancel = new CancellationTokenSource();
        var clock = new Clock(hold: true);
        var h = new Handler((_, _) => Busy());
        using var drive = new Drive(new Tokens(), h, clock);
        var pending = drive.Root("selected", cancel.Token);
        await clock.Waiting.Task.WaitAsync(TimeSpan.FromSeconds(3));
        cancel.Cancel();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => pending);
        Assert.Equal(1, h.Calls);
    }

    sealed class CutStream() : MemoryStream(new byte[] { 99 })
    {
        public override ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken cancellationToken = default) =>
            Position > 0 ? ValueTask.FromException<int>(new HttpIOException(HttpRequestError.ResponseEnded, Secret)) :
            base.ReadAsync(buffer, cancellationToken);
    }

    [Fact]
    public async Task InterruptedRangeDiscardsPartialBytesAndRechecksRevision()
    {
        int rangeCalls = 0, metadataCalls = 0;
        var clock = new Clock();
        var h = new Handler((_, req) => {
            if (req.RequestUri!.Query != "?alt=media") {
                metadataCalls++;
                return new(HttpStatusCode.OK) { Content = new StringContent("""{"version":"1","size":"8","trashed":false}""") };
            }
            var r = Assert.Single(req.Headers.Range!.Ranges);
            Assert.Equal(2L, r.From);
            Assert.Equal(4L, r.To);
            var response = new HttpResponseMessage(HttpStatusCode.PartialContent) {
                Content = ++rangeCalls == 1 ? new StreamContent(new CutStream()) : new ByteArrayContent([2, 3, 4])
            };
            response.Content.Headers.ContentRange = new ContentRangeHeaderValue(2, 4, 8);
            return response;
        });
        using var drive = new Drive(new Tokens(), h, clock);
        Assert.Equal(new byte[] {2, 3, 4}, await drive.VerifiedRange("selected", Fixture, 2, 3, default));
        Assert.Equal(2, rangeCalls);
        Assert.Equal(2, metadataCalls);
        Assert.Single(clock.Waits);
    }
}
