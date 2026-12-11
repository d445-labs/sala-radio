package com.d445labs.salaradio.gtfs

open class StaticValidatorException(message: String) : Exception(message)

class StaticValidatorMissingFileException(filename: String) : StaticValidatorException(
    "File $filename does not exists"
)

class StaticValidatorMissingFieldException(fieldName: String, filename: String) : StaticValidatorException(
    "Field $fieldName is missing in file $filename"
)

class StaticValidatorUnknownHeaderException(filename: String) : StaticValidatorException(
    "Cannot find header for file $filename"
)