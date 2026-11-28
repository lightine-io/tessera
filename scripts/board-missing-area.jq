# Card ids with no Area, epics aside (an epic may span several areas).
# Input: the cards array of board-check.yml.
def field($n): [.customFields[]? | select(.name == $n) | .value] | first;
.[]
| select((field("Type") | .name?) != "Epic")
| select(field("Area") as $a | $a == null or $a == [])
| .idReadable
