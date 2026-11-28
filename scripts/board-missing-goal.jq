# Card ids in Options, Next, Develop, Review, Test or Staging with no Goal. Every triaged
# card has one, process work included.
# Input: the cards array of board-check.yml.
def field($n): [.customFields[]? | select(.name == $n) | .value] | first;
.[]
| select(field("Goal") as $g | $g == null or $g == [])
| .idReadable
