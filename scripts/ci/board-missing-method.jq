# Card ids that have a Service (product work) and no Method.
# Input: the cards array of board-check.yml.
def field($n): [.customFields[]? | select(.name == $n) | .value] | first;
.[]
| select(field("Service") != null and (field("Method") as $m | $m == null or $m == []))
| .idReadable
