package sbooxify.core

import java.io.IOException

/** A problem worth telling the user about, in words fit for the screen. */
class PlayerError(message: String) extends Exception(message)

object PlayerError:
  def explain(problem: Throwable): String = problem match
    case e: PlayerError => e.getMessage
    case _: IOException => "Can't connect. Is Wi-Fi on?"
    case e              => s"Unexpected problem: $e"
