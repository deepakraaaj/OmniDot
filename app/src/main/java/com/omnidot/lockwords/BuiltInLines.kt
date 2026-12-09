package com.omnidot.lockwords

data class Quote(val text: String, val by: String?)

/**
 * Lines shown when the user has none for today. Attributed lines are from public-domain
 * sources: Thoreau (Walden), Emerson (essays), Marcus Aurelius (George Long), Epictetus
 * (Elizabeth Carter; Higginson; Long), Lao Tzu and Confucius (James Legge).
 * Everything else is original.
 */
object BuiltInLines {
    val all: List<Quote> = listOf(
        // Thoreau, Walden
        Quote("Simplify, simplify.", "Thoreau"),
        Quote("I went to the woods because I wished to live deliberately.", "Thoreau"),
        Quote("Our life is frittered away by detail.", "Thoreau"),
        Quote("Time is but the stream I go a-fishing in.", "Thoreau"),
        Quote("Morning is when I am awake and there is a dawn in me.", "Thoreau"),
        Quote("We must learn to reawaken and keep ourselves awake.", "Thoreau"),
        Quote("Let us spend one day as deliberately as Nature.", "Thoreau"),
        Quote("Heaven is under our feet as well as over our heads.", "Thoreau"),
        Quote("I never found the companion that was so companionable as solitude.", "Thoreau"),
        Quote("Things do not change; we change.", "Thoreau"),
        Quote("Only that day dawns to which we are awake.", "Thoreau"),
        Quote("There is more day to dawn. The sun is but a morning star.", "Thoreau"),

        // Emerson
        Quote("Trust thyself: every heart vibrates to that iron string.", "Emerson"),
        Quote("Nothing can bring you peace but yourself.", "Emerson"),
        Quote("Insist on yourself; never imitate.", "Emerson"),
        Quote("The years teach much which the days never know.", "Emerson"),
        Quote("In the woods, we return to reason and faith.", "Emerson"),
        Quote("We are never tired, so long as we can see far enough.", "Emerson"),
        Quote("Hitch your wagon to a star.", "Emerson"),
        Quote("Write it on your heart that every day is the best day in the year.", "Emerson"),

        // Marcus Aurelius, tr. George Long
        Quote("Look within. Within is the fountain of good.", "Marcus Aurelius"),
        Quote("The universe is transformation: life is opinion.", "Marcus Aurelius"),
        Quote("Men exist for the sake of one another.", "Marcus Aurelius"),
        Quote("Confine thyself to the present.", "Marcus Aurelius"),
        Quote("If it is not right, do not do it: if it is not true, do not say it.", "Marcus Aurelius"),
        Quote("Nothing happens to any man which he is not formed by nature to bear.", "Marcus Aurelius"),
        Quote("The best way of avenging thyself is not to become like the wrong doer.", "Marcus Aurelius"),
        Quote("Very little indeed is necessary for living a happy life.", "Marcus Aurelius"),


        // Epictetus
        Quote("Some things are in our control and others not.", "Epictetus"),
        Quote("Men are disturbed not by things, but by the views which they take of things.", "Epictetus"),
        Quote("First say to yourself what you would be; and then do what you have to do.", "Epictetus"),

        // Lao Tzu, tr. James Legge
        Quote("The journey of a thousand li commenced with a single step.", "Lao Tzu"),
        Quote("He who knows other men is discerning; he who knows himself is intelligent.", "Lao Tzu"),
        Quote("He who is satisfied with his lot is rich.", "Lao Tzu"),
        Quote("The softest thing in the world dashes against and overcomes the hardest.", "Lao Tzu"),

        // Confucius, Analects, tr. James Legge
        Quote("Learning without thought is labour lost; thought without learning is perilous.", "Confucius"),
        Quote("To see what is right and not to do it is want of courage.", "Confucius"),
        Quote("Is virtue a thing remote? I wish to be virtuous, and lo! virtue is at hand.", "Confucius"),

        // Original
        Quote("One small thing, done well, is enough for today.", null),
        Quote("Slow is still moving.", null),
        Quote("Drink some water. Look out a window.", null),
        Quote("You don't have to finish it today. Just begin.", null),
        Quote("Rest is part of the work.", null),
        Quote("Be kind to the person you were yesterday.", null),
        Quote("Today only needs today's effort.", null),
        Quote("The next step is usually a small one.", null),
        Quote("Notice one good thing before noon.", null),
        Quote("Breathe out a little longer than you breathe in.", null),
        Quote("Small days add up to big years.", null),
        Quote("A quiet morning is a good start.", null),
        Quote("Leave one thing better than you found it.", null),
        Quote("Say the kind thing you were thinking.", null),
        Quote("Missing a day is a pause, not a stop.", null),
        Quote("Put the phone down and look up for a while.", null),
        Quote("Do the thing you keep moving to tomorrow.", null),
        Quote("Go outside for ten minutes.", null),
        Quote("Progress is quieter than you expect.", null),
        Quote("You are allowed to start again at any hour.", null),
        Quote("Start with something small and close at hand.", null),
        Quote("Let today be ordinary and good.", null),
        Quote("Finish one thing before starting the next.", null),
        Quote("Listen a little more than you speak today.", null),
        Quote("Steady and unhurried is a fine way to go.", null),
        Quote("Write down one thing you're grateful for.", null),
        Quote("Not everything needs an answer right now.", null),
        Quote("Unclench your jaw. Drop your shoulders.", null),
        Quote("Show up, even briefly.", null),
        Quote("A walk often solves what sitting can't.", null),
        Quote("Tend to what you can reach.", null),
        Quote("Good habits are built on boring days.", null),
        Quote("Call someone you've been meaning to call.", null),
        Quote("It is enough to try again tomorrow.", null),
        Quote("Light, sleep, water, movement.", null),
        Quote("Read a page before you scroll.", null),
        Quote("Keep the promise you made to yourself.", null),
        Quote("Each dot is a quiet note that you were here.", null),
        Quote("Every filled dot was once just a decision.", null),
        Quote("Go gently. You're still learning.", null),
        Quote("Clear one corner of the desk.", null),
        Quote("Patience is a kind of progress too.", null),
        Quote("Your pace is your own.", null),
        Quote("The day is long enough for what matters.", null),
        Quote("Do less, but do it with care.", null),
        Quote("Notice what drains you, and what fills you.", null),
        Quote("Thank someone for something small.", null),
        Quote("Quiet effort still counts.", null),
        Quote("Let the first hour be calm.", null),
        Quote("It's fine to start before everything is settled.", null),
        Quote("Look up at the sky at least once today.", null),
        Quote("You've done hard days before.", null),
        Quote("Stand up and stretch for one full minute.", null),
        Quote("Eat something green today.", null),
        Quote("Mistakes are notes, not verdicts.", null),
        Quote("Return to the plan, not to the guilt.", null),
        Quote("Close the day kindly.", null),
        Quote("The streak is a record, not a ruler.", null),
        Quote("Make some room for nothing in particular.", null),
        Quote("Open the curtains and let the day in.", null),
        Quote("Sit still for one minute and just listen.", null),
        Quote("Put one thing back where it belongs.", null),
        Quote("Answer the message you've been avoiding, kindly.", null),
        Quote("Let the kettle boil without checking your phone.", null),
        Quote("Notice the weather on your way out.", null),
        Quote("A short rest now can save a long one later.", null),
        Quote("Pick one thing to let go of today.", null),
    )
}
