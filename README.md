# Smart home project
This android application is used to run several smart home devices powered by ESP chips (ESP8266 and ESP32)

# WIFI
Your phone must be in the same WIFI as your ESP devices

# UDP
This app uses UDP for the communication. To find the devices, it does a broadcast with the string 'detect'. 
All ESP devices will then return its answer containing the function of it (like 'LedMatrix' or 'LedStrip').
With that you can now select the device for your commands.
The commands are done with simple strings or binary arrays.

# Led Matrix
To install this on your ESP see [LedMatrix](https://github.com/darvader/LedMatrix)
Choose LedMatrix in the app.
There are different function you can choose like time, score board.

Select **LedMatrix → Time → Halloween** for floating ghosts, flickering pumpkins, and bats with a clock overlay.
This sends the UDP command `timeHalloween` and requires LED matrix firmware with Halloween mode support (mode ID 13).

Select **LedMatrix → Time → Volleyball** for a clock above an indoor volleyball hall, where players play rallies in front of a cheering crowd.
This sends the UDP command `timeVolleyball` and requires LED matrix firmware with Volleyball mode support (mode ID 14).

Select **LedMatrix → Time → Christmas** for a clock over a snowy village with a decorated tree, Santa's sleigh and a toy train.
This sends the UDP command `timeChristmas` and requires LED matrix firmware with Christmas mode support (mode ID 15).

Select **LedMatrix → Time → Batman** for a clock inside the glowing Batman symbol above Gotham City.
This sends the UDP command `timeBatman` and requires LED matrix firmware with Batman mode support (mode ID 16).

Select **LedMatrix → Time → Space battle** for a clock above a Star Wars story with a fleet battle, a lightsaber duel and the trench run on the Death Star.
This sends the UDP command `timeSpaceBattle` and requires LED matrix firmware with Space Battle mode support (mode ID 17).

Select **LedMatrix → Time → Silvester** for a New Year's Eve clock with fireworks above the Brandenburg Gate and a countdown to midnight on 31 December.
This sends the UDP command `timeSilvester` and requires LED matrix firmware with Silvester mode support (mode ID 19).

Select **LedMatrix → Time → Theme show** to play Christmas, Batman, Space battle, Halloween and Silvester in turn, two to two and a half minutes each. The Space battle story plays twice.
This sends the UDP command `timeThemes` and requires LED matrix firmware with Theme Show mode support (mode ID 18).

## Score Board
The score board is used to display the scores for a volleyball game.
### Live Score
It is basically the same, but it reads the live ticker from either TVV or DVV and shows it live on the score board.
