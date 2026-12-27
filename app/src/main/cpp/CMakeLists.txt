cmake_minimum_required(VERSION 3.22)
project(vesseld C)
# A program for the machines, not for the phone. Android only packages files with a library's name.
add_executable(vesseld vesseld.c)
set_target_properties(vesseld PROPERTIES PREFIX lib SUFFIX .so)
target_compile_options(vesseld PRIVATE -Os -Wall -Wextra -Werror)
target_link_options(vesseld PRIVATE -static -s)
