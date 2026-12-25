package sbooxify.core

import java.net.{SocketTimeoutException, UnknownHostException}

class PlayerErrorSuite extends munit.FunSuite:

  test("network trouble may pass, a refusal won't"):
    assert(PlayerError.mayPass(UnknownHostException("api.spotify.com")))
    assert(PlayerError.mayPass(SocketTimeoutException()))
    assert(PlayerError.mayPass(PlayerError("No Sonos found", mayPass = true)))
    assert(!PlayerError.mayPass(PlayerError("Sonos refused Play (701)")))
    assert(!PlayerError.mayPass(IllegalStateException()))
