package sbooxify.core

/** Works out where a song is, more finely than the whole seconds a Sonos reports.
  *
  * A reading of 13 means somewhere from 13 to 14 seconds, which bounds when the
  * song must have started. Each further reading narrows those bounds.
  *
  * All times are in milliseconds, from any clock that runs steadily.
  */
case class PlayClock(earliestStart: Long, latestStart: Long):

  def positionAt(now: Long): Long = now - (earliestStart + latestStart) / 2

  def heard(seconds: Int, now: Long): PlayClock =
    val fresh = PlayClock.from(seconds, now)
    val both = PlayClock(
      earliestStart.max(fresh.earliestStart),
      latestStart.min(fresh.latestStart)
    )
    // They can't both be right after a pause or a skip, so believe the new one
    if both.earliestStart > both.latestStart then fresh else both

object PlayClock:
  def from(seconds: Int, now: Long): PlayClock =
    PlayClock(now - (seconds + 1) * 1000L, now - seconds * 1000L)
