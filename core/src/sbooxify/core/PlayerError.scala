package sbooxify.core

import java.io.IOException

/** A problem worth telling the user about, in words fit for the screen.
  *
  * @param mayPass whether trying again shortly could help
  */
class PlayerError(message: String, val mayPass: Boolean = false) extends Exception(message)

object PlayerError:
  /** Wi-Fi takes a few seconds to return after the tablet wakes. */
  def mayPass(problem: Throwable): Boolean = problem match
    case e: PlayerError => e.mayPass
    case _: IOException => true
    case _              => false

  def explain(problem: Throwable): String = problem match
    case e: PlayerError => e.getMessage
    case _: IOException => "Can't connect. Is Wi-Fi on?"
    case e              => s"Unexpected problem: $e"
