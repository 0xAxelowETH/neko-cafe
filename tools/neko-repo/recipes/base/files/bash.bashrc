# $PREFIX/etc/bash.bashrc - read by every interactive bash in Neko Cafe.
# Put your own settings in ~/.bashrc (read after this file).

[ -z "$PS1" ] && return

# Prompt: ~/folder $   (folder in orange, like a ginger cat)
PS1='\[\e[38;5;208m\]\w\[\e[0m\] \$ '

alias ls='ls --color=auto'
alias ll='ls -lah'
alias la='ls -A'

HISTFILE="$HOME/.bash_history"
HISTSIZE=2000
HISTCONTROL=ignoredups
shopt -s checkwinsize histappend
