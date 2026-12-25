# ADR-20261225-remove_content_channel — The app has no content channel

- SDD template version: 2
- ADL entry: 20261225-01, 20261225-02, 20261225-03, 20261225-04
- Name: Nestor
- Status: Accepted

## Context

The content channel is a part of `core`. The session gives it each content item of the service and each change of the connection state. The channel gives each item to each receiver that is registered. It was made so that the content of the views can go to a receiver outside the app, e.g. a sender to a wireless display.

The state on 2026-12-25, version 0.6.0:

- The channel has one receiver: the receiver of the screen. It gives each item to the view logics Conversation and Commands. No other code registers a receiver. Nothing sends the JSON of an item to another device.
- These parts exist only for a second receiver: the queue of each receiver, the removal of a slow or failed receiver, the essential receiver, the items that a late receiver gets first (CHANNEL_REPLAY_MAX), the JSON of an item for a receiver, and the original text of the service that each item keeps for it.
- The order of the items by `seq` and the loads are in the session, not in the channel.
- The model reads the spoken text and the word times of an entry, and the item `speech_timing`. No view uses them. A receiver of the channel was their only planned user.

Two cases of a second display were examined. Neither needs the channel:

- **The car screen.** ADR-20261221-android_auto_view makes the car view a second UI on the view state of the conversation. Android Auto is a projection: the app draws the car screen in its own process.
- **Smart glasses.** The examined product is Brilliant Labs Halo. That "Halo" is this product is an assumption. Its display is a round area of 256 × 256 pixels. A host draws on it with text commands and bitmaps over Bluetooth LE, with a maximum of 512 bytes in each packet. The glasses run small Lua scripts and have about 690 KB of memory for them. The maker gives host libraries for Python, Flutter and Web Bluetooth, and none for Kotlin. Thus the glasses cannot take the JSON of the service and make a view from it. The phone must make the content of the display. That is the work of the view logics: they put the entries together, start the content again at each load, keep the last entries and add the states of the microphone, of the voice and of a call. A receiver of the channel gets only the items: a module for the glasses would have to do that work a second time.

The issue #24 of the repository asked if the channel is still needed.

## Options and evaluation

The first question was the way to a second display:

| Criterion | A second UI on the view states | A second receiver of the channel |
| --- | --- | --- |
| Logic that a new display module needs | None: it draws a view state | The work of the view logics again, and a second way to the states of the session |
| A slow link to the display | The module always draws the newest state | The items wait in a queue; the channel removes a receiver whose queue is full |
| Actions from the display, e.g. a button | The actions of the views | None: the channel has one direction |
| The word times of the speech | Not in a view state | In the items |
| Parts of the channel for more receivers | No user | Their first user; the JSON for a receiver stays without a user |

The user selected the second UI on the view states, also for the glasses.

The second question was the channel itself:

| Option | Evaluation |
| --- | --- |
| Keep the channel | No change. The parts for more receivers, their requirements, their scenario and their tests stay without a user. |
| Keep the channel with one receiver, remove the parts for more receivers | Less code. The channel then only passes each item on: a part between the session and the view logics with no function of its own. |
| Remove the whole channel | The session gives the items to the view logics. The smallest design. A later receiver outside the app needs a new design. |

## Decision

1. Each further display of the app is a second UI on the view states of `core`: the car view and a later view for smart glasses. It is no receiver of content items.
2. The app has no content channel. The session gives each content item, in the order of `seq`, and each change of the connection state to the view logics Conversation and Commands.
3. The removal is complete. These go, with no replacement: the interface for a receiver, the queue of each receiver, the removal of a slow or failed receiver, the essential receiver, the items for a late receiver with CHANNEL_REPLAY_MAX, the JSON of an item for a receiver, and the original text of the service in each item.
4. The app has no interface for a receiver outside the app. REQ-022, REQ-023 and QAS-007 go, with the feature group "Content channel" of SRS. No requirement about a channel stays.
5. An error of one view logic on one item or on one change gives a WARNING. The other view logic still gets it, and each view logic gets the next ones.
6. A change of the connection state is not a content item. It has no `seq`, no `time` and no type name.
7. The app writes no content item as JSON.
8. The feature groups of SRS and the flows of DESIGN after the removed ones get new numbers: no gap stays.

Not part of this decision:

- The model keeps the spoken text and the word times of an entry and the item `speech_timing`. If they stay without a user is a separate decision.
- The view for smart glasses itself. It needs its own decision when the product and its SDK are known.

## Consequences

- `core` has one part less. The way of a content item is: room link, session, view logics.
- The session and the view logics run on the same thread. The session gives an item to the view logics directly: no queue is between them. The limit QUEUE_MAX stays for the other queues of `core`.
- The session still checks the schema, the load and `seq` of each item, and still tells the view logics each change of the connection state with its load. The view logics still start their content again at a new load.
- The item `app.connection` is no longer an item with the envelope of the service that a receiver can read as JSON. It is only the message of the session to the view logics.
- The spoken text, the word times and the item `speech_timing` have no user and no planned user. A view of the word times needs a change of a view state in `core`.
- A view for smart glasses is a new module as the module of the car view. It reads the view states and sends the actions of the views. `core` does not change for it, except for content that no view state has, e.g. the word times.
- A receiver outside the app process, e.g. a device that makes its own view from the JSON of the service, is not possible without a new design.

SDD items that change with the implementation:

| Document | Item | Change |
| --- | --- | --- |
| PRD | In scope: the line about the abstract content channel | Goes |
| PRD | Out of scope: the receiver of a wireless display in the line about the interfaces | Goes |
| PRD | Non-functional requirements, Modifiability | QAS-007 goes |
| SRS | REQ-023 | Goes |
| SRS | REQ-022 and the feature group "Content channel" | Go |
| SRS | Default values: CHANNEL_REPLAY_MAX | Goes |
| QAS | QAS-007 and its line in the summary table | Go |
| DESIGN | 1 Overview, 2 Architectural drivers | No channel and no new receiver |
| DESIGN | 3 System context | The node "Other receiver" and its relation go |
| DESIGN | 4 Containers | The app has no content channel |
| DESIGN | 5.1 Components | The component "content channel" goes from the diagram and the table. The session gives the items to the view logics. The model does not write an item back as JSON |
| DESIGN | 5.1.2 | Keeps the checks of the session, the loads and the order by `seq`. The statements about receivers, queues of receivers, the items for a late receiver and a later sender go |
| DESIGN | 6.1 Container interfaces | The interface "App: content channel" goes. The statement about the original JSON text for a receiver goes |
| DESIGN | 7.1 and 7.2 | The participant "content channel" goes |
| DESIGN | 7.6 A second receiver | Goes |
| DESIGN | 8.3 Content items as received | No receiver of the word times. The item `app.connection` is the message of the session to the view logics |
| STP | The tests of the channel, of a second receiver and of the JSON for a receiver | Go or change with the tests |
| STR | The report of the last test run | A new run |

Code and tests that change with the implementation:

- The content channel of `core` goes. The session and the start of `core` no longer use it.
- The content items lose the original text of the service. The model loses the JSON of an item for a receiver.
- The tests of the channel go: the class `ContentChannelTest`, `SessionTest.aFullQueueOfTheContentChannelRemovesTheSlowReceiver` and `FunctionalTest.aSecondReceiverGetsTheItemsOfTheScreenInTheSameOrder`.
- The tests of the session read the items through a receiver of the channel today. They need another way to read what the session gives.
- The tests of the model that check the JSON for a receiver change or go.

## Related ADL items

- 20261214-11: `core` holds the state, the actions and the logic of each view; a new UI draws the same states. This decision uses it.
- 20261214-13: the abstract content channel. This decision replaces it.
- 20261214-25: the item `app.connection` in the channel, the items for a late receiver, the queue of each receiver. This decision replaces it.
- 20261215-03: each receiver replaces its content at the start of a load; the start of the items for a late receiver. The view logics keep the first part.
- 20261215-30: the maximum QUEUE_MAX of each queue; the removal of a receiver whose queue is full. The maximum stays for the other queues.
- 20261215-49 and 20261215-50: the essential receiver. This decision replaces them.
- 20261215-51: the load number of each item. It stays.
- 20261215-61: a receiver gets the original JSON text of the service. This decision replaces it.

## Related Design items

- Sections 1, 2, 3, 4 and 5.1 with the component table.
- Section 5.1.1 The separate UI.
- Section 5.1.2 The content channel.
- Section 6.1, interface "App: content channel".
- Section 6.2.2 Views: state and actions.
- Sections 7.1, 7.2 and 7.6.
- Section 8.3 Content items as received.
- ADR-20261221-android_auto_view: the same pattern for the car view. It is on the default branch. The module `car_projection` of version 0.6.0 does not use the channel.

## Related Quality Attributes

- QAS-007 — A second receiver of the content channel: goes.
- QAS-006 — A second UI module: supports the decision. A further display is a UI on the same states and actions.
- QAS-008 — Tests of the logic: stays. The tests of the session need a new way to read the items.

## Related Requirements

SRS requirement IDs: REQ-022, REQ-023
